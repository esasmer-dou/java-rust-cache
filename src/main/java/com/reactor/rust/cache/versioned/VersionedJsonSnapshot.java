package com.reactor.rust.cache.versioned;

import com.reactor.rust.cache.core.RedisCacheException;
import com.reactor.rust.cache.core.RustCache;
import com.reactor.rust.json.DirectJsonWriter;
import com.reactor.rust.json.NativeJsonPlan;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class VersionedJsonSnapshot implements AutoCloseable {

    private static final long MAX_BATCH_BYTES = 1024 * 1024;

    private final RustCache cache;
    private final String namespace;
    private final String version;
    private final long fencingToken;
    private final long dataTtlMillis;
    private final int batchSize;
    private final List<String> keys;
    private final List<byte[]> values;
    private final ByteEntries byteEntries;
    private long batchBytes;
    private int written;
    private boolean published;
    private long nativeBatch;
    private boolean closed;
    private boolean failed;
    private boolean writingDirect;
    private boolean writingPlan;

    @FunctionalInterface
    public interface PlanPacketConsumer extends NativeJsonPlan.PacketConsumer {
        void append(int planId, ByteBuffer packet, int length);

        @Override
        default void accept(int planId, ByteBuffer packet, int length) {
            append(planId, packet, length);
        }
    }

    @FunctionalInterface
    public interface PlanPacketProducer {
        void produce(PlanPacketConsumer consumer);
    }

    VersionedJsonSnapshot(
            RustCache cache,
            String namespace,
            String version,
            long fencingToken,
            long dataTtlMillis,
            int batchSize) {
        this(cache, namespace, version, fencingToken, dataTtlMillis, batchSize, false);
    }

    VersionedJsonSnapshot(RustCache cache, String namespace, String version, long fencingToken,
            long dataTtlMillis, int batchSize, boolean owned) {
        this.cache = cache;
        this.namespace = namespace;
        this.version = version;
        this.fencingToken = fencingToken;
        this.dataTtlMillis = dataTtlMillis;
        this.batchSize = batchSize;
        this.nativeBatch = owned ? cache.createOwnedSnapshot(namespace, version, dataTtlMillis, batchSize) : 0;
        this.keys = nativeBatch == 0 ? new ArrayList<>(batchSize) : null;
        this.values = nativeBatch == 0 ? new ArrayList<>(batchSize) : null;
        try {
            this.byteEntries = nativeBatch == 0 ? new LegacyEntries() : new NativeEntries(cache, nativeBatch);
        } catch (RuntimeException | Error failure) {
            if (nativeBatch != 0) cache.closeOwnedSnapshot(nativeBatch);
            throw failure;
        }
    }

    public String version() {
        return version;
    }

    public boolean supportsDirectWrites() {
        ensureOpen();
        return nativeBatch != 0 && cache.supportsOwnedSnapshotDirect();
    }

    public boolean supportsPlanWrites() {
        ensureOpen();
        return nativeBatch != 0 && cache.supportsOwnedSnapshotPlan();
    }

    /**
     * Explicit flat-plan opt-in. The producer runs once and must synchronously append exactly
     * one borrowed packet, on this thread. No packet, consumer, or JDBC row may escape the
     * callback. Requires an owned fenced batch and plan-append capability before invocation.
     * Encoding and append use one JNI call; any failure poisons publication, with no fallback.
     */
    public void putByIdPlan(long id, PlanPacketProducer producer) {
        putPlan(0, id, null, null, producer);
    }

    public void putIndexPlan(String name, String value, PlanPacketProducer producer) {
        putPlan(1, 0, name, value, producer);
    }

    public void putMetaPlan(PlanPacketProducer producer) {
        putPlan(2, 0, null, null, producer);
    }

    private void putPlan(int kind, long id, String name, String value, PlanPacketProducer producer) {
        ensureOpen();
        PlanAppend append = null;
        try {
            if (!supportsPlanWrites()) {
                throw new RedisCacheException("JSON-plan writes require an owned snapshot and native plan-append support");
            }
            Objects.requireNonNull(producer, "producer");
            if (kind == 1) {
                name = VersionedJsonKeys.sanitize(name);
                value = VersionedJsonKeys.sanitize(value);
            }
            append = new PlanAppend(kind, id, name, value);
            writingPlan = true;
            producer.produce(append);
            if (!append.used || append.rejected || failed) throw new RedisCacheException("JSON-plan producer failed or appended no packet");
        } catch (RuntimeException | Error failure) {
            failed = true;
            throw failure;
        } finally {
            if (append != null) append.active = false;
            writingPlan = false;
        }
    }

    private final class PlanAppend implements PlanPacketConsumer {
        private final Thread owner = Thread.currentThread();
        private final int kind;
        private final long id;
        private final String name;
        private final String value;
        private volatile boolean active = true;
        private volatile boolean rejected;
        private boolean used;

        private PlanAppend(int kind, long id, String name, String value) {
            this.kind = kind;
            this.id = id;
            this.name = name;
            this.value = value;
        }

        @Override
        public void append(int planId, ByteBuffer packet, int length) {
            if (Thread.currentThread() != owner || !active) {
                if (active) rejected = true;
                throw new RedisCacheException("JSON-plan consumer is scoped to its producer thread and callback");
            }
            try {
                if (used || failed) throw new RedisCacheException("JSON-plan producer may append only one packet");
                used = true;
                if (planId <= 0 || packet == null || !packet.isDirect() || length < 2
                        || length > 16 * 1024 || length > packet.limit()) {
                    throw new IllegalArgumentException("JSON-plan packet requires a positive plan and 2..16384 direct bytes at offset zero");
                }
                cache.putOwnedSnapshotPlan(nativeBatch, kind, id, name, value, planId, packet, length);
            } catch (RuntimeException | Error failure) {
                failed = true;
                throw failure;
            }
        }
    }

    /**
     * Opt-in direct encoding into caller-owned scratch, from its position to its limit (at most 1 MiB).
     * Requires an owned snapshot/fenced lease and direct-append native support. The writer is called
     * once, synchronously, without retry or heap fallback. It must not retain the buffer, re-enter
     * this snapshot, or share the buffer concurrently. Position and limit are restored on return.
     * Rust copies the encoded range before returning; the scratch may then be reused. Any failure
     * poisons this snapshot, even if caught by the caller. Already flushed versioned keys expire
     * normally, but the failed snapshot cannot publish its pointer.
     */
    public <T> void putByIdDirect(long id, T value, DirectJsonWriter<? super T> writer, ByteBuffer scratch) {
        putDirect(0, id, null, null, value, writer, scratch);
    }

    /** Same bounded, single-invocation contract as {@link #putByIdDirect}. */
    public <T> void putIndexDirect(String name, String indexValue, T value,
            DirectJsonWriter<? super T> writer, ByteBuffer scratch) {
        putDirect(1, 0, name, indexValue, value, writer, scratch);
    }

    /** Same bounded, single-invocation contract as {@link #putByIdDirect}. */
    public <T> void putMetaDirect(T value, DirectJsonWriter<? super T> writer, ByteBuffer scratch) {
        putDirect(2, 0, null, null, value, writer, scratch);
    }

    private <T> void putDirect(int kind, long id, String name, String indexValue, T value,
            DirectJsonWriter<? super T> writer, ByteBuffer scratch) {
        ensureOpen();
        try {
            if (!supportsDirectWrites()) {
                throw new RedisCacheException("Direct snapshot writes require a native-owned snapshot and direct-append support");
            }
            Objects.requireNonNull(writer, "writer");
            Objects.requireNonNull(scratch, "scratch");
            int offset = scratch.position();
            int limit = scratch.limit();
            int available = limit - offset;
            if (!scratch.isDirect() || scratch.isReadOnly() || available <= 0 || available > MAX_BATCH_BYTES) {
                throw new IllegalArgumentException("Snapshot scratch must be writable direct storage with 1..1048576 remaining bytes");
            }
            if (kind == 1) {
                name = VersionedJsonKeys.sanitize(name);
                indexValue = VersionedJsonKeys.sanitize(indexValue);
            }
            writingDirect = true;
            int length;
            try {
                length = writer.write(value, scratch, offset);
            } finally {
                scratch.limit(limit);
                scratch.position(offset);
            }
            if (failed) throw new RedisCacheException("snapshot failed during direct encoding");
            if (length <= 0 || length > available) {
                throw new RedisCacheException("Snapshot direct JSON exceeds its scratch bound or returned an invalid length: " + length);
            }
            cache.putOwnedSnapshotDirect(nativeBatch, kind, id, name, indexValue, scratch, offset, length);
        } catch (RuntimeException | Error failure) {
            failed = true;
            throw failure;
        } finally {
            writingDirect = false;
        }
    }

    public void putById(long id, byte[] json) {
        ensureOpen();
        try {
            byteEntries.putById(id, json);
        } catch (RuntimeException | Error failure) {
            failed = true;
            throw failure;
        }
    }

    public void putIndex(String indexName, String indexValue, byte[] json) {
        ensureOpen();
        try {
            byteEntries.putIndex(indexName, indexValue, json);
        } catch (RuntimeException | Error failure) {
            failed = true;
            throw failure;
        }
    }

    public void putMeta(byte[] json) {
        ensureOpen();
        try {
            byteEntries.putMeta(json);
        } catch (RuntimeException | Error failure) {
            failed = true;
            throw failure;
        }
    }

    public void putMeta(String json) {
        ensureOpen();
        try {
            Objects.requireNonNull(json, "json");
            putMeta(json.getBytes(StandardCharsets.UTF_8));
        } catch (RuntimeException | Error failure) {
            failed = true;
            throw failure;
        }
    }

    // Choose storage once per snapshot; native row appends do not traverse legacy batching.
    private sealed interface ByteEntries permits NativeEntries, LegacyEntries {
        void putById(long id, byte[] json);
        void putIndex(String name, String value, byte[] json);
        void putMeta(byte[] json);
    }

    private static final class NativeEntries implements ByteEntries {
        private final RustCache cache;
        private final long batch;

        private NativeEntries(RustCache cache, long batch) {
            this.cache = cache;
            this.batch = batch;
        }

        @Override public void putById(long id, byte[] json) {
            cache.putOwnedSnapshot(batch, 0, id, null, null, json);
        }

        @Override public void putIndex(String name, String value, byte[] json) {
            cache.putOwnedSnapshot(batch, 1, 0, VersionedJsonKeys.sanitize(name),
                    VersionedJsonKeys.sanitize(value), json);
        }

        @Override public void putMeta(byte[] json) {
            cache.putOwnedSnapshot(batch, 2, 0, null, null, json);
        }
    }

    private final class LegacyEntries implements ByteEntries {
        @Override public void putById(long id, byte[] json) {
            putInternal(VersionedJsonKeys.idKey(namespace, version, id), json);
        }

        @Override public void putIndex(String name, String value, byte[] json) {
            putInternal(VersionedJsonKeys.indexKey(namespace, version, name, value), json);
        }

        @Override public void putMeta(byte[] json) {
            putInternal(VersionedJsonKeys.metaKey(namespace, version), json);
        }
    }

    int publish() {
        return publish(null);
    }

    int publish(com.reactor.rust.cache.lock.CacheLock lock) {
        ensureOpen();
        requirePublicationActive();
        if (nativeBatch != 0) {
            if (lock == null) throw new RedisCacheException("Native snapshot requires its fenced lease");
            int count = lock.commitOwnedSnapshot(nativeBatch, fencingToken);
            published = true;
            close();
            return count;
        }
        if (lock != null && lock.snapshotFence() > 0) {
            int tail = lock.commitSnapshot(VersionedJsonKeys.currentKey(namespace), fencingToken,
                    version, dataTtlMillis, keys.toArray(String[]::new), values.toArray(byte[][]::new));
            keys.clear();
            values.clear();
            batchBytes = 0;
            published = true;
            return written + tail;
        }
        flush();
        requirePublicationActive();
        boolean pointerUpdated = cache.publishFencedVersion(
                VersionedJsonKeys.currentKey(namespace),
                fencingToken,
                version,
                dataTtlMillis
        );
        if (!pointerUpdated) {
            throw new RedisCacheException(
                    "snapshot publish rejected because a newer writer already published namespace: " + namespace
            );
        }
        published = true;
        return written + 1;
    }

    private void requirePublicationActive() {
        if (Thread.currentThread().isInterrupted()) {
            failed = true;
            throw new RedisCacheException("Snapshot refresh interrupted before publication");
        }
    }

    private void putInternal(String key, byte[] json) {
        Objects.requireNonNull(json, "json");
        if (published) {
            throw new RedisCacheException("snapshot already published");
        }
        // Versioned keys are ASCII-escaped; include their bytes and RESP framing in the bound.
        long entryBytes = (long) key.length() + json.length + 64;
        if (batchBytes + entryBytes > MAX_BATCH_BYTES) {
            flush();
        }
        keys.add(key);
        values.add(json);
        batchBytes += entryBytes;
        if (keys.size() >= batchSize || batchBytes >= MAX_BATCH_BYTES) {
            flush();
        }
    }

    private void ensureOpen() {
        if (writingPlan) {
            failed = true;
            throw new RedisCacheException("snapshot cannot be re-entered by its JSON-plan producer");
        }
        if (failed) throw new RedisCacheException("snapshot failed; writes and publish are forbidden");
        if (writingDirect) {
            failed = true;
            throw new RedisCacheException("snapshot cannot be re-entered by its direct writer");
        }
        if (published || closed) throw new RedisCacheException("snapshot is closed or already published");
    }

    @Override
    public void close() {
        if (writingPlan) {
            failed = true;
            throw new RedisCacheException("snapshot cannot be closed by its JSON-plan producer");
        }
        if (writingDirect) {
            failed = true;
            throw new RedisCacheException("snapshot cannot be closed by its direct writer");
        }
        if (closed) return;
        closed = true;
        if (nativeBatch != 0) {
            cache.closeOwnedSnapshot(nativeBatch);
            nativeBatch = 0;
        } else {
            keys.clear();
            values.clear();
            batchBytes = 0;
        }
    }

    private void flush() {
        if (keys.isEmpty()) {
            return;
        }
        String[] keyArray = keys.toArray(String[]::new);
        byte[][] valueArray = values.toArray(byte[][]::new);
        written += cache.setManyBytes(keyArray, valueArray, dataTtlMillis);
        keys.clear();
        values.clear();
        batchBytes = 0;
    }
}
