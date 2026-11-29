package com.reactor.rust.cache.versioned;

import com.reactor.rust.cache.core.RustCache;
import com.reactor.rust.cache.lock.CacheLock;

import java.time.Instant;
import java.util.Objects;

public final class VersionedJsonCacheWriter {

    private final RustCache cache;
    private final String namespace;
    private final int batchSize;
    private CacheLock snapshotLease;

    public static VersionedJsonCacheWriter create(RustCache cache, String namespace) {
        return create(cache, namespace, VersionedJsonKeys.DEFAULT_BATCH_SIZE);
    }

    public static VersionedJsonCacheWriter create(RustCache cache, String namespace, int batchSize) {
        return new VersionedJsonCacheWriter(
                Objects.requireNonNull(cache, "cache"),
                VersionedJsonKeys.normalizeNamespace(namespace),
                batchSize);
    }

    VersionedJsonCacheWriter(RustCache cache, String namespace, int batchSize) {
        this.cache = cache;
        this.namespace = namespace;
        this.batchSize = VersionedJsonKeys.requireBatchSize(batchSize);
    }

    public String fenceKey() { return VersionedJsonKeys.fenceKey(namespace); }

    public VersionedJsonCacheWriter withLease(CacheLock lease) {
        VersionedJsonCacheWriter scoped = new VersionedJsonCacheWriter(cache, namespace, batchSize);
        scoped.snapshotLease = Objects.requireNonNull(lease, "lease");
        return scoped;
    }

    /**
     * Direct encoding is explicitly selected per row via {@link VersionedJsonSnapshot#putByIdDirect};
     * it requires snapshot batching enabled and a native library advertising direct append support.
     * Existing byte-array callbacks and feature defaults are unchanged.
     */
    public SnapshotResult refreshSnapshotWithLock(
            String lockName,
            long lockTtlMillis,
            long dataTtlMillis,
            SnapshotCallback callback) {
        Objects.requireNonNull(callback, "callback");
        SnapshotResult[] result = new SnapshotResult[1];
        boolean ran = cache.locks().runSnapshotChecked(
                lockName,
                lockTtlMillis,
                fenceKey(),
                lock -> result[0] = refreshSnapshot(dataTtlMillis, callback, lock, lockTtlMillis));
        return ran ? result[0] : SnapshotResult.skippedResult();
    }

    public SnapshotResult refreshSnapshot(long dataTtlMillis, SnapshotCallback callback) throws Exception {
        return refreshSnapshot(dataTtlMillis, callback, snapshotLease, 0);
    }

    private SnapshotResult refreshSnapshot(
            long dataTtlMillis,
            SnapshotCallback callback,
            CacheLock lock,
            long lockTtlMillis) throws Exception {
        Objects.requireNonNull(callback, "callback");
        if (dataTtlMillis <= 0) {
            throw new IllegalArgumentException("dataTtlMillis must be positive");
        }
        requireRefreshActive();
        long fencingToken = lock != null && lock.snapshotFence() > 0
                ? lock.snapshotFence() : cache.increment(VersionedJsonKeys.fenceKey(namespace));
        if (fencingToken <= 0) {
            throw new IllegalStateException("Redis returned an invalid snapshot fencing token");
        }
        String version = newVersion(fencingToken);
        try (VersionedJsonSnapshot snapshot = new VersionedJsonSnapshot(
                cache,
                namespace,
                version,
                fencingToken,
                dataTtlMillis,
                batchSize,
                lock != null && lock.snapshotFence() > 0
        )) {
            callback.write(snapshot);
            requireRefreshActive();
            if (lock != null && lock.snapshotFence() == 0 && lockTtlMillis > 0) {
                lock.ensureValid();
                if (!lock.renew(lockTtlMillis)) {
                    throw new IllegalStateException("Redis lock lease could not be renewed before publishing snapshot");
                }
                lock.ensureValid();
            }
            if (lock != null) lock.ensureValid();
            requireRefreshActive();
            int written = snapshot.publish(lock);
            return SnapshotResult.publishedResult(version, written);
        }
    }

    private static void requireRefreshActive() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException("Snapshot refresh interrupted before publication");
        }
    }

    private static String newVersion(long fencingToken) {
        return Instant.now().toEpochMilli() + "-" + fencingToken;
    }

    @FunctionalInterface
    public interface SnapshotCallback {
        void write(VersionedJsonSnapshot snapshot) throws Exception;
    }

    public record SnapshotResult(boolean published, boolean skippedLocked, String version, int writtenKeys) {

        static SnapshotResult skippedResult() {
            return new SnapshotResult(false, true, "", 0);
        }

        static SnapshotResult publishedResult(String version, int writtenKeys) {
            return new SnapshotResult(true, false, version, writtenKeys);
        }
    }
}
