package com.reactor.rust.cache.core;

import com.reactor.rust.cache.api.RustCacheReader;
import com.reactor.rust.cache.api.RustCacheWriter;
import com.reactor.rust.cache.api.NativeCacheResponseHandle;
import com.reactor.rust.cache.config.RustCacheConfig;
import com.reactor.rust.cache.config.RedisAccessMode;
import com.reactor.rust.cache.internal.nativebridge.NativeRedisBridge;
import com.reactor.rust.cache.lock.RustCacheLocks;
import com.reactor.rust.cache.versioned.VersionedJsonCacheReader;
import com.reactor.rust.cache.versioned.VersionedJsonCacheWriter;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

public final class RustCache implements RustCacheReader, RustCacheWriter, AutoCloseable {

    private final RustCacheConfig config;
    private final int clientId;
    private volatile RustCacheLocks locks;
    private volatile boolean closed;

    private RustCache(RustCacheConfig config) {
        this.config = Objects.requireNonNull(config, "config");
        this.clientId = NativeRedisBridge.createClient(config);
    }

    static RustCache create(RustCacheConfig config) {
        return new RustCache(config);
    }

    public RustCacheConfig config() {
        return config;
    }

    /**
     * Explicit startup hook for generated public edge policies, before REST routes are frozen.
     * The cache remains open until the HTTP server has drained. No edge mode is enabled by default.
     */
    public void installPublicEdgePolicies(java.util.function.IntConsumer registration) {
        ensureOpen();
        requireRead();
        Objects.requireNonNull(registration, "registration").accept(clientId);
    }

    public RustCacheReader reader() {
        requireRead();
        return this;
    }

    public RustCacheWriter writer() {
        requireWrite();
        return this;
    }

    public RustCacheLocks locks() {
        requireWrite();
        RustCacheLocks current = locks;
        if (current == null) {
            synchronized (this) {
                current = locks;
                if (current == null) {
                    current = new RustCacheLocks(this);
                    locks = current;
                }
            }
        }
        return current;
    }

    public VersionedJsonCacheReader versionedJsonReader(String namespace) {
        requireRead();
        return VersionedJsonCacheReader.create(this, namespace);
    }

    public VersionedJsonCacheReader versionedJsonReader(String namespace, long versionCacheMillis) {
        requireRead();
        return VersionedJsonCacheReader.create(this, namespace, versionCacheMillis);
    }

    public VersionedJsonCacheWriter versionedJsonWriter(String namespace) {
        requireWrite();
        return VersionedJsonCacheWriter.create(this, namespace);
    }

    public VersionedJsonCacheWriter versionedJsonWriter(String namespace, int batchSize) {
        requireWrite();
        return VersionedJsonCacheWriter.create(this, namespace, batchSize);
    }

    @Override
    public byte[] getBytes(String key) {
        ensureOpen();
        requireRead();
        return NativeRedisBridge.get(clientId, requireKey(key));
    }

    public String getString(String key) {
        byte[] value = getBytes(key);
        return value == null ? null : new String(value, StandardCharsets.UTF_8);
    }

    /** Native HTTP handoff for explicit pass-through reads; no Java body array or completion future. */
    public int getDeferredJson(String key, int miss, int stale, int error,
                               long freshUntilMillis, boolean serveStale, boolean staleHeader) {
        ensureOpen();
        requireRead();
        return NativeRedisBridge.getDeferredJson(clientId, requireKey(key), miss, stale, error,
                freshUntilMillis, serveStale, staleHeader);
    }

    /** Metadata plans are bounded and owned by this native client, not a process-global registry. */
    public int registerDeferredVersion(String namespace, long cacheMillis, long maxAgeMillis, boolean serveStale) {
        ensureOpen(); requireRead();
        return NativeRedisBridge.registerDeferredVersion(clientId, namespace, cacheMillis, maxAgeMillis, serveStale);
    }

    public void invalidateDeferredVersion(int planId) {
        ensureOpen(); requireRead();
        NativeRedisBridge.nativeInvalidateDeferredVersion(clientId, planId);
    }

    public int getDeferredVersionedJson(int planId, String suffix, int miss, int notReady,
                                        int stale, int error, boolean staleHeader) {
        ensureOpen(); requireRead();
        return NativeRedisBridge.nativeGetDeferredVersionedJson(clientId, planId, suffix,
                miss, notReady, stale, error, staleHeader);
    }

    public int getDeferredVersionedJsonById(int planId, long id, int miss, int notReady,
                                            int stale, int error, boolean staleHeader) {
        ensureOpen(); requireRead();
        return NativeRedisBridge.getDeferredVersionedJsonById(clientId, planId, id,
                miss, notReady, stale, error, staleHeader);
    }

    @Override
    public CompletableFuture<byte[]> getBytesAsync(String key) {
        ensureOpen();
        requireRead();
        return NativeRedisBridge.getAsync(clientId, requireKey(key), config.readTimeoutMs());
    }

    @Override
    public CompletableFuture<NativeCacheResponseHandle> getNativeJsonAsync(String key) {
        ensureOpen();
        requireRead();
        return NativeRedisBridge.getNativeJsonAsync(
                clientId,
                requireKey(key),
                config.readTimeoutMs()
        );
    }

    @Override
    public byte[][] mgetBytes(String... keys) {
        ensureOpen();
        requireRead();
        if (keys == null) {
            throw new IllegalArgumentException("keys must not be null");
        }
        String[] checked = new String[keys.length];
        for (int i = 0; i < keys.length; i++) {
            checked[i] = requireKey(keys[i]);
        }
        return NativeRedisBridge.mget(clientId, checked);
    }

    @Override
    public boolean exists(String key) {
        ensureOpen();
        requireRead();
        return NativeRedisBridge.exists(clientId, requireKey(key));
    }

    @Override
    public long ttlMillis(String key) {
        ensureOpen();
        requireRead();
        return NativeRedisBridge.ttl(clientId, requireKey(key));
    }

    @Override
    public boolean setBytes(String key, byte[] value) {
        return setBytes(key, value, 0);
    }

    @Override
    public boolean setBytes(String key, byte[] value, long ttlMillis) {
        ensureOpen();
        requireWrite();
        return NativeRedisBridge.set(clientId, requireKey(key), requireValue(value), requireTtl(ttlMillis));
    }

    public boolean setString(String key, String value, long ttlMillis) {
        Objects.requireNonNull(value, "value");
        return setBytes(key, value.getBytes(StandardCharsets.UTF_8), ttlMillis);
    }

    @Override
    public boolean setBytesNx(String key, byte[] value, long ttlMillis) {
        ensureOpen();
        requireWrite();
        return NativeRedisBridge.setNx(clientId, requireKey(key), requireValue(value), requireTtl(ttlMillis));
    }

    @Override
    public int setManyBytes(String[] keys, byte[][] values, long ttlMillis) {
        ensureOpen();
        requireWrite();
        requireTtl(ttlMillis);
        if (keys == null || values == null) {
            throw new IllegalArgumentException("keys and values must not be null");
        }
        if (keys.length != values.length) {
            throw new IllegalArgumentException("keys and values length must match");
        }
        String[] checkedKeys = new String[keys.length];
        byte[][] checkedValues = new byte[values.length][];
        for (int i = 0; i < keys.length; i++) {
            checkedKeys[i] = requireKey(keys[i]);
            checkedValues[i] = requireValue(values[i]);
        }
        return NativeRedisBridge.setMany(clientId, checkedKeys, checkedValues, ttlMillis);
    }

    @Override
    public long delete(String key) {
        ensureOpen();
        requireWrite();
        return NativeRedisBridge.delete(clientId, requireKey(key));
    }

    @Override
    public long increment(String key) {
        return increment(key, 0);
    }

    @Override
    public long increment(String key, long ttlMillis) {
        ensureOpen();
        requireWrite();
        return NativeRedisBridge.increment(clientId, requireKey(key), requireTtl(ttlMillis));
    }

    @Override
    public boolean expire(String key, long ttlMillis) {
        ensureOpen();
        requireWrite();
        if (ttlMillis <= 0) {
            throw new IllegalArgumentException("ttlMillis must be positive for expire");
        }
        return NativeRedisBridge.expire(clientId, requireKey(key), ttlMillis);
    }

    public String metricsJson() {
        return NativeRedisBridge.metricsJson();
    }

    public void resetMetrics() {
        NativeRedisBridge.resetMetrics();
    }

    public boolean acquireLock(String key, String ownerToken, long ttlMillis) {
        ensureOpen();
        requireWrite();
        return NativeRedisBridge.acquireLock(clientId, requireKey(key), ownerToken, ttlMillis);
    }

    public boolean supportsSnapshotBatch() {
        return config.snapshotBatchEnabled()
                && config.topology() != com.reactor.rust.cache.config.RedisTopology.CLUSTER
                && NativeRedisBridge.supportsSnapshotBatch();
    }

    public long createOwnedSnapshot(String namespace, String version, long ttl, int count) {
        ensureOpen();
        requireWrite();
        return supportsSnapshotBatch() && NativeRedisBridge.supportsOwnedSnapshotBatch()
                ? NativeRedisBridge.createOwnedSnapshot(clientId, namespace, version, ttl, count) : 0;
    }

    public void putOwnedSnapshot(long batch, int kind, long id, String name, String value, byte[] json) {
        ensureOpen();
        requireWrite();
        NativeRedisBridge.putOwnedSnapshot(clientId, batch, kind, id, name, value, Objects.requireNonNull(json, "json"));
    }

    public boolean supportsOwnedSnapshotDirect() {
        return supportsSnapshotBatch() && NativeRedisBridge.supportsOwnedSnapshotBatch()
                && NativeRedisBridge.supportsOwnedSnapshotDirect();
    }

    /** Copies a bounded direct range into native-owned storage in one JNI append, without replay. */
    public void putOwnedSnapshotDirect(long batch, int kind, long id, String name, String value,
            ByteBuffer json, int offset, int length) {
        ensureOpen();
        requireWrite();
        if (!supportsOwnedSnapshotDirect()) {
            throw new RedisCacheException("Native direct snapshot append is unavailable");
        }
        NativeRedisBridge.putOwnedSnapshotDirect(clientId, batch, kind, id, name, value, json, offset, length);
    }

    public int commitOwnedSnapshot(long batch, String key, String owner, long fence) {
        ensureOpen();
        requireWrite();
        return NativeRedisBridge.commitOwnedSnapshot(clientId, batch, key, owner, fence);
    }

    /** Optional fused JSON-plan encoding and owned append; not part of the Redis ABI version. */
    public boolean supportsOwnedSnapshotPlan() {
        return supportsSnapshotBatch() && NativeRedisBridge.supportsOwnedSnapshotBatch()
                && NativeRedisBridge.supportsOwnedSnapshotPlan();
    }

    /** Borrows a direct packet at offset zero for one synchronous JNI encode+append, without replay. */
    public void putOwnedSnapshotPlan(long batch, int kind, long id, String name, String value,
            int planId, ByteBuffer packet, int length) {
        ensureOpen();
        requireWrite();
        if (!supportsOwnedSnapshotPlan()) {
            throw new RedisCacheException("Native JSON-plan snapshot append is unavailable");
        }
        NativeRedisBridge.putOwnedSnapshotPlan(clientId, batch, kind, id, name, value, planId, packet, length);
    }

    public void closeOwnedSnapshot(long batch) { NativeRedisBridge.closeOwnedSnapshot(clientId, batch); }

    public long beginSnapshot(String key, String owner, String fence, long ttl) {
        ensureOpen();
        requireWrite();
        return NativeRedisBridge.beginSnapshot(clientId, requireKey(key), owner, requireKey(fence), ttl);
    }

    public int commitSnapshot(String key, String owner, String current, long fence, String version,
                              long ttl, String[] keys, byte[][] values) {
        ensureOpen();
        requireWrite();
        return NativeRedisBridge.commitSnapshot(clientId, key, owner, current, fence, version, ttl, keys, values);
    }

    public boolean renewLock(String key, String ownerToken, long ttlMillis) {
        ensureOpen();
        requireWrite();
        return NativeRedisBridge.renewLock(clientId, requireKey(key), ownerToken, ttlMillis);
    }

    /** Internal lock control: opt-in, standalone fenced snapshots, existing async runtime only. */
    public long startNativeSnapshotRenewal(String key, String ownerToken, long ttlMillis) {
        ensureOpen();
        requireWrite();
        if (!supportsSnapshotBatch()) {
            throw new RedisCacheException("Native renewal requires standalone fenced snapshot-batch support");
        }
        return NativeRedisBridge.startLeaseRenewal(clientId, requireKey(key), ownerToken, ttlMillis);
    }

    public boolean releaseLock(String key, String ownerToken) {
        ensureOpen();
        requireWrite();
        return NativeRedisBridge.releaseLock(clientId, requireKey(key), ownerToken);
    }

    public boolean publishFencedVersion(
            String currentKey,
            long fencingToken,
            String version,
            long ttlMillis) {
        ensureOpen();
        requireWrite();
        if (fencingToken <= 0) {
            throw new IllegalArgumentException("fencingToken must be positive");
        }
        Objects.requireNonNull(version, "version");
        if (version.isBlank()) {
            throw new IllegalArgumentException("version must not be blank");
        }
        if (ttlMillis <= 0) {
            throw new IllegalArgumentException("ttlMillis must be positive");
        }
        return NativeRedisBridge.publishFencedVersion(
                clientId,
                requireKey(currentKey),
                fencingToken,
                version,
                ttlMillis
        );
    }

    @Override
    public void close() {
        if (closed) return;
        NativeRedisBridge.requireExternalLeaseControlThread();
        synchronized (this) {
            if (!closed) {
                try {
                    RustCacheLocks currentLocks = locks;
                    if (currentLocks != null) {
                        currentLocks.close();
                    }
                } finally {
                    closed = true;
                    NativeRedisBridge.closeClient(clientId);
                }
            }
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new RedisCacheException("RustCache is closed");
        }
    }

    private void requireRead() {
        requireCapability(true, "read");
    }

    private void requireWrite() {
        requireCapability(false, "write");
    }

    private void requireCapability(boolean read, String operation) {
        RedisAccessMode mode = config.accessMode();
        boolean allowed = read ? mode.readable() : mode.writable();
        if (!allowed) {
            throw new RedisCacheException(
                    "Redis " + operation + " operation is disabled by reactor.cache.redis.access-mode="
                            + mode.wireValue());
        }
    }

    private static String requireKey(String key) {
        if (key == null || key.isEmpty()) {
            throw new IllegalArgumentException("key must not be empty");
        }
        return key;
    }

    private static byte[] requireValue(byte[] value) {
        return Objects.requireNonNull(value, "value");
    }

    private static long requireTtl(long ttlMillis) {
        if (ttlMillis < 0) {
            throw new IllegalArgumentException("ttlMillis must not be negative");
        }
        return ttlMillis;
    }
}
