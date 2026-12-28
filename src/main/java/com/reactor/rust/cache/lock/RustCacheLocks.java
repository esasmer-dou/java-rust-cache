package com.reactor.rust.cache.lock;

import com.reactor.rust.cache.core.RedisCacheException;
import com.reactor.rust.cache.core.RustCache;
import com.reactor.rust.cache.internal.nativebridge.NativeRedisBridge;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public final class RustCacheLocks implements AutoCloseable {

    private static final AtomicInteger THREAD_SEQUENCE = new AtomicInteger();
    private static final ThreadFactory RENEWAL_THREAD_FACTORY = new RenewalThreadFactory();
    public static final String NATIVE_RENEWAL_PROPERTY = "reactor.cache.lock.native-renewal";

    private final RustCache cache;
    private final boolean nativeRenewal;
    private final Set<CacheLock> activeLocks = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicLong renewalSchedules = new AtomicLong();
    private final Runnable sharedRenewTask = new SharedRenewTask(this);
    private volatile ScheduledThreadPoolExecutor renewalExecutor;
    private ScheduledFuture<?> sharedRenewal;
    private long sharedIntervalMillis = Long.MAX_VALUE;

    public RustCacheLocks(RustCache cache) {
        this(cache, nativeRenewalEnabled(System.getProperty(NATIVE_RENEWAL_PROPERTY)));
    }

    RustCacheLocks(RustCache cache, boolean nativeRenewal) {
        this.cache = Objects.requireNonNull(cache, "cache");
        this.nativeRenewal = nativeRenewal;
    }

    private synchronized ScheduledThreadPoolExecutor ensureRenewalExecutor() {
        ScheduledThreadPoolExecutor exec = renewalExecutor;
        if (exec == null) {
            exec = new ScheduledThreadPoolExecutor(1, RENEWAL_THREAD_FACTORY);
            exec.setKeepAliveTime(30, TimeUnit.SECONDS);
            exec.allowCoreThreadTimeOut(true);
            exec.setRemoveOnCancelPolicy(true);
            exec.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
            exec.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);
            renewalExecutor = exec;
        }
        return exec;
    }

    static boolean nativeRenewalEnabled(String configured) {
        return configured != null && "true".equalsIgnoreCase(configured.trim());
    }

    public CacheLock tryAcquire(String name, long ttlMillis) {
        return tryAcquire(name, ttlMillis, null);
    }

    private CacheLock tryAcquire(String name, long ttlMillis, String fenceKey) {
        ensureOpen();
        String lockKey = lockKey(name);
        String ownerToken = ownerToken();
        if (ttlMillis <= 0) {
            throw new IllegalArgumentException("ttlMillis must be positive");
        }
        long fence = 0;
        boolean acquired;
        if (fenceKey != null && cache.supportsSnapshotBatch()) {
            fence = cache.beginSnapshot(lockKey, ownerToken, fenceKey, ttlMillis);
            acquired = fence > 0;
        } else {
            acquired = cache.acquireLock(lockKey, ownerToken, ttlMillis);
        }
        if (!acquired) {
            return null;
        }
        CacheLock lock = new CacheLock(cache, lockKey, ownerToken, this);
        lock.snapshotFence(fence);
        activeLocks.add(lock);
        if (closed.get()) {
            lock.close();
            throw new RedisCacheException("Redis lock manager is closed");
        }
        return lock;
    }

    public boolean runOnce(String name, long ttlMillis, ThrowingRunnable task) {
        Objects.requireNonNull(task, "task");
        return runOnceChecked(name, ttlMillis, new CheckedTaskAdapter(task));
    }

    public boolean runOnceChecked(String name, long ttlMillis, ThrowingLockRunnable task) {
        return runOnceChecked(name, ttlMillis, null, task);
    }

    public boolean runSnapshotChecked(String name, long ttlMillis, String fenceKey, ThrowingLockRunnable task) {
        return runOnceChecked(name, ttlMillis, Objects.requireNonNull(fenceKey, "fenceKey"), task);
    }

    private boolean runOnceChecked(String name, long ttlMillis, String fenceKey, ThrowingLockRunnable task) {
        Objects.requireNonNull(task, "task");
        if (nativeRenewal && (fenceKey == null || !cache.supportsSnapshotBatch())) {
            throw new RedisCacheException("Native renewal is restricted to standalone fenced snapshot-batch tasks");
        }
        if (nativeRenewal) NativeRedisBridge.requireExternalLeaseControlThread();
        CacheLock lock = tryAcquire(name, ttlMillis, fenceKey);
        if (lock == null) {
            return false;
        }
        ScheduledFuture<?> renewal = null;
        try (lock) {
            ensureOpen();
            lock.ensureValid();
            renewal = startRenewer(lock, ttlMillis);
            task.run(lock);
            if (!lock.snapshotCommitted()) lock.ensureValid();
            return true;
        } catch (Exception e) {
            throw new RedisCacheException("Locked cache task failed: " + name, e);
        } finally {
            if (renewal != null) {
                renewal.cancel(true);
            }
        }
    }

    private ScheduledFuture<?> startRenewer(CacheLock lock, long ttlMillis) {
        if (nativeRenewal) {
            lock.startNativeRenewal(ttlMillis);
            return null;
        }
        long intervalMillis = Math.max(1L, ttlMillis / 3L);
        if (ttlMillis >= 300) {
            lock.scheduleRenewal(ttlMillis);
            startSharedRenewer(intervalMillis);
            return null;
        }
        // Tiny leases keep their original per-lock cadence and do not force
        // a manager-wide millisecond wakeup after the short task has ended.
        synchronized (this) {
            ensureOpen();
            ScheduledThreadPoolExecutor exec = ensureRenewalExecutor();
            exec.allowCoreThreadTimeOut(false);
            renewalSchedules.incrementAndGet();
            return exec.scheduleWithFixedDelay(
                    new SingleLockRenewTask(lock, ttlMillis),
                    intervalMillis,
                    intervalMillis,
                    TimeUnit.MILLISECONDS);
        }
    }

    private synchronized void startSharedRenewer(long intervalMillis) {
        ensureOpen();
        ScheduledThreadPoolExecutor exec = ensureRenewalExecutor();
        exec.allowCoreThreadTimeOut(false);
        if (intervalMillis >= sharedIntervalMillis) return;
        if (sharedRenewal != null) sharedRenewal.cancel(false);
        sharedIntervalMillis = intervalMillis;
        renewalSchedules.incrementAndGet();
        sharedRenewal = exec.scheduleWithFixedDelay(
                sharedRenewTask, intervalMillis, intervalMillis, TimeUnit.MILLISECONDS);
    }

    private void renewActiveLocks() {
        for (CacheLock lock : activeLocks) {
            lock.renewIfDue(System.nanoTime());
        }
        refreshSharedRenewer();
    }

    synchronized void removeActiveLock(CacheLock lock) {
        activeLocks.remove(lock);
        refreshSharedRenewer();
    }

    private synchronized void refreshSharedRenewer() {
        long interval = Long.MAX_VALUE;
        if (!closed.get()) {
            for (CacheLock lock : activeLocks) {
                interval = Math.min(interval, lock.sharedRenewalIntervalMillis());
            }
        }
        ScheduledThreadPoolExecutor exec = renewalExecutor;
        if (exec != null) {
            exec.allowCoreThreadTimeOut(interval == Long.MAX_VALUE);
        }
        if (interval == sharedIntervalMillis) return;
        if (sharedRenewal != null) sharedRenewal.cancel(false);
        sharedRenewal = null;
        sharedIntervalMillis = Long.MAX_VALUE;
        if (interval != Long.MAX_VALUE) startSharedRenewer(interval);
    }

    long renewalSchedulesForTest() { return renewalSchedules.get(); }

    synchronized long sharedIntervalMillisForTest() { return sharedIntervalMillis; }

    int renewalPoolSizeForTest() {
        ScheduledThreadPoolExecutor exec = renewalExecutor;
        return exec == null ? 0 : exec.getPoolSize();
    }

    int renewalQueueSizeForTest() {
        ScheduledThreadPoolExecutor exec = renewalExecutor;
        return exec == null ? 0 : exec.getQueue().size();
    }

    boolean renewalAllowsCoreTimeoutForTest() {
        ScheduledThreadPoolExecutor exec = renewalExecutor;
        return exec == null || exec.allowsCoreThreadTimeOut();
    }

    boolean awaitRenewalTerminationForTest(long timeout, TimeUnit unit) throws InterruptedException {
        ScheduledThreadPoolExecutor exec = renewalExecutor;
        return exec == null || exec.awaitTermination(timeout, unit);
    }

    @Override
    public void close() {
        if (!closed.get()) NativeRedisBridge.requireExternalLeaseControlThread();
        if (closed.compareAndSet(false, true)) {
            ScheduledThreadPoolExecutor exec = renewalExecutor;
            if (exec != null) {
                exec.shutdownNow();
            }
            for (CacheLock lock : activeLocks) {
                try {
                    lock.close();
                } catch (RuntimeException ignored) {
                    // The lease still expires by TTL if Redis is unavailable during shutdown.
                }
            }
            activeLocks.clear();
            refreshSharedRenewer();
        }
    }

    private void ensureOpen() {
        if (closed.get()) {
            throw new RedisCacheException("Redis lock manager is closed");
        }
    }

    private static String lockKey(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("lock name must not be blank");
        }
        return "lock:" + name.trim();
    }

    static String ownerToken() {
        long sequence = TokenRandomHolder.SEQUENCE.getAndIncrement();
        if (sequence < 0) {
            throw new IllegalStateException("Redis lease owner sequence exhausted");
        }
        return TokenRandomHolder.PREFIX + ':' + Long.toHexString(sequence);
    }

    private static final class RenewalThreadFactory implements ThreadFactory {
        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(
                    null,
                    task,
                    "java-rust-cache-lock-renewer-" + THREAD_SEQUENCE.incrementAndGet(),
                    256L * 1024L);
            thread.setDaemon(true);
            return thread;
        }
    }

    private static final class CheckedTaskAdapter implements ThrowingLockRunnable {
        private final ThrowingRunnable task;

        private CheckedTaskAdapter(ThrowingRunnable task) {
            this.task = task;
        }

        @Override
        public void run(CacheLock lock) throws Exception {
            task.run();
            lock.ensureValid();
        }
    }

    private static final class SingleLockRenewTask implements Runnable {
        private final CacheLock lock;
        private final long ttlMillis;

        private SingleLockRenewTask(CacheLock lock, long ttlMillis) {
            this.lock = lock;
            this.ttlMillis = ttlMillis;
        }

        @Override
        public void run() {
            try {
                if (!lock.renew(ttlMillis)) {
                    lock.markLost();
                }
            } catch (RuntimeException e) {
                lock.markLost();
            }
        }
    }

    private static final class SharedRenewTask implements Runnable {
        private final RustCacheLocks owner;

        private SharedRenewTask(RustCacheLocks owner) {
            this.owner = owner;
        }

        @Override
        public void run() {
            owner.renewActiveLocks();
        }
    }

    private static final class TokenRandomHolder {
        private static final char[] HEX = "0123456789abcdef".toCharArray();
        private static final String PREFIX = prefix();
        private static final AtomicLong SEQUENCE = new AtomicLong();

        private static String prefix() {
            byte[] bytes = new byte[16];
            if (!readUrandom(bytes)) {
                SecureRandomFallback.fill(bytes);
            }
            char[] hex = new char[32];
            for (int i = 0; i < 16; i++) {
                int v = bytes[i] & 0xFF;
                hex[i << 1] = HEX[v >>> 4];
                hex[(i << 1) + 1] = HEX[v & 0xF];
            }
            return new String(hex);
        }

        private static boolean readUrandom(byte[] target) {
            File devUrandom = new File("/dev/urandom");
            if (!devUrandom.exists()) return false;
            try (FileInputStream in = new FileInputStream(devUrandom)) {
                int off = 0;
                while (off < target.length) {
                    int n = in.read(target, off, target.length - off);
                    if (n <= 0) return false;
                    off += n;
                }
                return true;
            } catch (IOException ignored) {
                return false;
            }
        }
    }

    /** Isolated JCA SecureRandom fallback used only on platforms without /dev/urandom (e.g. Windows). */
    private static final class SecureRandomFallback {
        private static void fill(byte[] bytes) {
            new java.security.SecureRandom().nextBytes(bytes);
        }
    }

    @FunctionalInterface
    public interface ThrowingRunnable {
        void run() throws Exception;
    }

    @FunctionalInterface
    public interface ThrowingLockRunnable {
        void run(CacheLock lock) throws Exception;
    }
}
