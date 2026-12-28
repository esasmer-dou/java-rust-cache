package com.reactor.rust.cache.lock;

import com.reactor.rust.cache.core.RustCache;
import com.reactor.rust.cache.core.RedisCacheException;
import com.reactor.rust.cache.internal.nativebridge.NativeRedisBridge;

import java.util.Objects;
import java.util.function.Consumer;

public final class CacheLock implements AutoCloseable {

    private final RustCache cache;
    private final String key;
    private final String ownerToken;
    private final Consumer<CacheLock> closeListener;
    private final RustCacheLocks ownerLocks;
    private volatile boolean closed;
    private volatile boolean lost;
    private long snapshotFence;
    private boolean snapshotCommitted;
    private volatile long renewalTtlMillis;
    private long nextRenewalNanos;
    private volatile long nativeRenewalHandle;

    CacheLock(RustCache cache, String key, String ownerToken, Consumer<CacheLock> closeListener) {
        this.cache = Objects.requireNonNull(cache, "cache");
        this.key = Objects.requireNonNull(key, "key");
        this.ownerToken = Objects.requireNonNull(ownerToken, "ownerToken");
        this.closeListener = Objects.requireNonNull(closeListener, "closeListener");
        this.ownerLocks = null;
    }

    CacheLock(RustCache cache, String key, String ownerToken, RustCacheLocks ownerLocks) {
        this.cache = Objects.requireNonNull(cache, "cache");
        this.key = Objects.requireNonNull(key, "key");
        this.ownerToken = Objects.requireNonNull(ownerToken, "ownerToken");
        this.closeListener = null;
        this.ownerLocks = Objects.requireNonNull(ownerLocks, "ownerLocks");
    }

    private void notifyClosed() {
        if (ownerLocks != null) ownerLocks.removeActiveLock(this);
        else closeListener.accept(this);
    }

    public synchronized boolean renew(long ttlMillis) {
        if (nativeRenewalHandle != 0) {
            throw new IllegalStateException("Manual renewal cannot overlap native renewal");
        }
        if (closed) {
            return false;
        }
        if (lost) {
            return false;
        }
        if (ttlMillis <= 0) {
            throw new IllegalArgumentException("ttlMillis must be positive");
        }
        boolean renewed = cache.renewLock(key, ownerToken, ttlMillis);
        if (!renewed) {
            markLost();
        }
        return renewed;
    }

    public boolean isValid() {
        if (nativeRenewalHandle != 0) refreshNativeValidity();
        return !closed && !lost;
    }

    private synchronized void refreshNativeValidity() {
        if (!closed && !lost && nativeRenewalHandle != 0
                && !NativeRedisBridge.leaseRenewalValid(nativeRenewalHandle)) {
            lost = true;
        }
    }

    public void ensureValid() {
        if (nativeRenewalHandle != 0) refreshNativeValidity();
        if (lost) {
            throw new RedisCacheException("Redis lock lease was lost before the protected task completed: " + key);
        }
        if (closed) {
            throw new RedisCacheException("Redis lock is already closed: " + key);
        }
    }

    void markLost() {
        lost = true;
    }

    void startNativeRenewal(long ttlMillis) {
        NativeRedisBridge.requireExternalLeaseControlThread();
        synchronized (this) {
            ensureValid();
            if (snapshotFence <= 0 || nativeRenewalHandle != 0) {
                throw new IllegalStateException("Native renewal requires one fenced snapshot lease");
            }
            nativeRenewalHandle = cache.startNativeSnapshotRenewal(key, ownerToken, ttlMillis);
            if (nativeRenewalHandle <= 0) {
                throw new RedisCacheException("Native renewal returned an invalid lease handle");
            }
        }
    }

    private void requireExternalNativeControlThread() {
        if (nativeRenewalHandle != 0) NativeRedisBridge.requireExternalLeaseControlThread();
    }

    private void stopNativeRenewal() {
        if (nativeRenewalHandle != 0) {
            // Do not forget the handle or release/commit while a drain is unacknowledged.
            boolean valid = NativeRedisBridge.stopLeaseRenewal(nativeRenewalHandle);
            nativeRenewalHandle = 0;
            if (!valid) lost = true;
        }
    }

    synchronized void scheduleRenewal(long ttlMillis) {
        renewalTtlMillis = ttlMillis;
        nextRenewalNanos = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(ttlMillis / 3);
    }

    long sharedRenewalIntervalMillis() {
        long ttl = renewalTtlMillis;
        return !closed && !lost && ttl >= 300 ? ttl / 3 : Long.MAX_VALUE;
    }

    synchronized boolean renewIfDue(long nowNanos) {
        if (renewalTtlMillis == 0 || closed || lost || nowNanos - nextRenewalNanos < 0) return false;
        try {
            if (renew(renewalTtlMillis)) {
                nextRenewalNanos = System.nanoTime()
                        + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(renewalTtlMillis / 3);
                return true;
            }
        } catch (RuntimeException error) {
            markLost();
        }
        return false;
    }

    void snapshotFence(long fence) { snapshotFence = fence; }

    public long snapshotFence() { return snapshotFence; }

    boolean snapshotCommitted() { return snapshotCommitted; }

    /** Serializes commit with renewal/close; a successful commit releases the remote lease atomically. */
    public int commitSnapshot(String current, long fence, String version, long ttl,
                                            String[] keys, byte[][] values) {
        requireExternalNativeControlThread();
        synchronized (this) {
            ensureValid();
            if (snapshotFence <= 0 || snapshotFence != fence) {
                throw new IllegalStateException("Snapshot lease does not own this fencing token");
            }
            stopNativeRenewal();
            ensureValid();
            int written = cache.commitSnapshot(key, ownerToken, current, fence, version, ttl, keys, values);
            return completeSnapshotCommit(written);
        }
    }

    public int commitOwnedSnapshot(long batch, long fence) {
        requireExternalNativeControlThread();
        synchronized (this) {
            ensureValid();
            if (snapshotFence <= 0 || snapshotFence != fence) {
                throw new IllegalStateException("Snapshot lease does not own this fencing token");
            }
            stopNativeRenewal();
            ensureValid();
            return completeSnapshotCommit(cache.commitOwnedSnapshot(batch, key, ownerToken, fence));
        }
    }

    private int completeSnapshotCommit(int written) {
        if (written <= 0) {
            markLost();
            throw new RedisCacheException("Snapshot commit rejected: expired lease or newer fenced writer");
        }
        snapshotCommitted = true;
        closed = true;
        notifyClosed();
        return written;
    }

    @Override
    public void close() {
        requireExternalNativeControlThread();
        synchronized (this) {
            if (!closed) {
                stopNativeRenewal();
                closed = true;
                try {
                    cache.releaseLock(key, ownerToken);
                } finally {
                    notifyClosed();
                }
            }
        }
    }
}
