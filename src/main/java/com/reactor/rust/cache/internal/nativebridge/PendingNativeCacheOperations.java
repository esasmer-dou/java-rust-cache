package com.reactor.rust.cache.internal.nativebridge;

import com.reactor.rust.cache.api.NativeCacheResponseHandle;
import com.reactor.rust.cache.core.RedisCacheException;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.locks.LockSupport;

final class PendingNativeCacheOperations {

    private static final int SLOT_COUNT = 4096;
    private static final int SLOT_MASK = SLOT_COUNT - 1;
    // Stride each slot across a 64-byte cache line (16 refs @ 4B compressed oops) to prevent false sharing.
    private static final int SLOT_STRIDE_SHIFT = 4;
    private static final long WATCHDOG_POLL_NANOS = TimeUnit.MILLISECONDS.toNanos(250L);

    private final AtomicLong callbackIds = new AtomicLong(1);
    private final AtomicReferenceArray<PendingFuture<?>> fastSlots =
            new AtomicReferenceArray<>(SLOT_COUNT << SLOT_STRIDE_SHIFT);
    private final ConcurrentHashMap<Long, PendingFuture<?>> overflow = new ConcurrentHashMap<>();
    private final AtomicInteger activeCount = new AtomicInteger();
    private final AtomicBoolean watchdogStarted = new AtomicBoolean();
    private final AtomicBoolean watchdogParked = new AtomicBoolean();
    private volatile Thread watchdogThread;

    <T> PendingFuture<T> beginFuture(int clientId) {
        long callbackId = nextCallbackId();
        PendingFuture<T> future = new PendingFuture<>(this, callbackId, clientId);
        putPending(future);
        return future;
    }

    PendingBytes beginBytes(int clientId) {
        PendingFuture<byte[]> future = beginFuture(clientId);
        return new PendingBytes(future.callbackId, future);
    }

    PendingNativeJson beginNativeJson(int clientId) {
        PendingFuture<NativeCacheResponseHandle> future = beginFuture(clientId);
        return new PendingNativeJson(future.callbackId, future);
    }

    void accepted(PendingFuture<?> future, int timeoutMs) {
        long guardTimeoutMs = Math.max(1L, timeoutMs) + 1_000L;
        future.deadlineMillis = System.currentTimeMillis() + guardTimeoutMs;
        if (watchdogStarted.get()) {
            if (watchdogParked.get() && watchdogParked.compareAndSet(true, false)) {
                Thread thread = watchdogThread;
                if (thread != null) {
                    LockSupport.unpark(thread);
                }
            }
        } else if (watchdogStarted.compareAndSet(false, true)) {
            startWatchdog();
        }
    }

    void accepted(long callbackId, CompletableFuture<?> future, int timeoutMs) {
        if (future instanceof PendingFuture<?> pending) {
            accepted(pending, timeoutMs);
            return;
        }
        long guardTimeoutMs = Math.max(1L, timeoutMs) + 1_000L;
        future.orTimeout(guardTimeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .whenComplete((ignored, error) -> removePending(callbackId));
    }

    void rejected(long callbackId, CompletableFuture<?> future, String message) {
        if (removePending(callbackId) != null) {
            future.completeExceptionally(new RedisCacheException(message));
        }
    }

    void rejected(long callbackId, CompletableFuture<?> future, Throwable error) {
        if (removePending(callbackId) != null) {
            RuntimeException failure = error instanceof RuntimeException runtime
                    ? runtime
                    : new RedisCacheException("Native Redis async operation failed", error);
            future.completeExceptionally(failure);
        }
    }

    @SuppressWarnings("unchecked")
    boolean completeBytes(long callbackId, byte[] value, String errorMessage) {
        PendingFuture<?> operation = removePending(callbackId);
        if (operation == null) {
            return false;
        }
        if (errorMessage == null) {
            return ((PendingFuture<byte[]>) operation).complete(value);
        }
        return operation.completeExceptionally(new RedisCacheException(errorMessage));
    }

    @SuppressWarnings("unchecked")
    boolean completeNativeJson(long callbackId, int nativeId, String errorMessage) {
        PendingFuture<?> operation = removePending(callbackId);
        if (operation == null) {
            return false;
        }
        if (errorMessage != null) {
            return operation.completeExceptionally(new RedisCacheException(errorMessage));
        }
        NativeCacheResponseHandle handle = nativeId > 0
                ? new NativeCacheResponseHandle(nativeId)
                : null;
        return ((PendingFuture<NativeCacheResponseHandle>) operation).complete(handle);
    }

    void closeClient(int clientId) {
        RedisCacheException error = new RedisCacheException("Native Redis client was closed");
        for (int i = 0; i < SLOT_COUNT; i++) {
            int idx = i << SLOT_STRIDE_SHIFT;
            PendingFuture<?> operation = fastSlots.get(idx);
            if (operation != null && operation.clientId == clientId
                    && fastSlots.compareAndSet(idx, operation, null)) {
                activeCount.decrementAndGet();
                operation.completeExceptionally(error);
            }
        }
        if (!overflow.isEmpty()) {
            for (var entry : overflow.entrySet()) {
                PendingFuture<?> operation = entry.getValue();
                if (operation.clientId == clientId && overflow.remove(entry.getKey(), operation)) {
                    activeCount.decrementAndGet();
                    operation.completeExceptionally(error);
                }
            }
        }
    }

    int size() {
        return activeCount.get();
    }

    private void startWatchdog() {
        Thread thread = new Thread(this::watchdogLoop, "rust-cache-async-watchdog");
        thread.setDaemon(true);
        watchdogThread = thread;
        thread.start();
    }

    private void watchdogLoop() {
        while (!Thread.currentThread().isInterrupted()) {
            if (activeCount.get() == 0) {
                watchdogParked.set(true);
                if (activeCount.get() == 0) {
                    LockSupport.park();
                    watchdogParked.set(false);
                    if (Thread.currentThread().isInterrupted()) {
                        return;
                    }
                    continue;
                }
                watchdogParked.set(false);
            }
            LockSupport.parkNanos(WATCHDOG_POLL_NANOS);
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            if (activeCount.get() == 0) {
                continue;
            }
            long now = System.currentTimeMillis();
            for (int i = 0; i < SLOT_COUNT; i++) {
                int idx = i << SLOT_STRIDE_SHIFT;
                PendingFuture<?> operation = fastSlots.get(idx);
                if (operation == null) {
                    continue;
                }
                long deadline = operation.deadlineMillis;
                if (deadline != 0L && now >= deadline
                        && fastSlots.compareAndSet(idx, operation, null)) {
                    activeCount.decrementAndGet();
                    operation.completeExceptionally(new TimeoutException("Native Redis async guard timeout exceeded"));
                }
            }
            if (!overflow.isEmpty()) {
                for (var entry : overflow.entrySet()) {
                    PendingFuture<?> operation = entry.getValue();
                    long deadline = operation.deadlineMillis;
                    if (deadline != 0L && now >= deadline && overflow.remove(entry.getKey(), operation)) {
                        activeCount.decrementAndGet();
                        operation.completeExceptionally(new TimeoutException("Native Redis async guard timeout exceeded"));
                    }
                }
            }
        }
    }

    private void putPending(PendingFuture<?> entry) {
        int slot = ((int) (entry.callbackId & SLOT_MASK)) << SLOT_STRIDE_SHIFT;
        if (fastSlots.compareAndSet(slot, null, entry)) {
            activeCount.incrementAndGet();
            return;
        }
        overflow.put(entry.callbackId, entry);
        activeCount.incrementAndGet();
    }

    PendingFuture<?> removePending(long callbackId) {
        int slot = ((int) (callbackId & SLOT_MASK)) << SLOT_STRIDE_SHIFT;
        PendingFuture<?> existing = fastSlots.get(slot);
        if (existing != null && existing.callbackId == callbackId
                && fastSlots.compareAndSet(slot, existing, null)) {
            activeCount.decrementAndGet();
            return existing;
        }
        if (overflow.isEmpty()) {
            return null;
        }
        PendingFuture<?> removed = overflow.remove(callbackId);
        if (removed != null) {
            activeCount.decrementAndGet();
        }
        return removed;
    }

    private long nextCallbackId() {
        long callbackId = callbackIds.getAndIncrement();
        if (callbackId > 0) {
            return callbackId;
        }
        throw new IllegalStateException("Native cache callback id space exhausted");
    }

    static final class PendingFuture<T> extends CompletableFuture<T> {
        private final PendingNativeCacheOperations owner;
        final long callbackId;
        final int clientId;
        volatile long deadlineMillis;

        PendingFuture(PendingNativeCacheOperations owner, long callbackId, int clientId) {
            this.owner = owner;
            this.callbackId = callbackId;
            this.clientId = clientId;
        }

        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            boolean cancelled = super.cancel(mayInterruptIfRunning);
            if (cancelled) {
                owner.removePending(callbackId);
            }
            return cancelled;
        }
    }

    record PendingBytes(long callbackId, CompletableFuture<byte[]> future) {}

    record PendingNativeJson(
            long callbackId,
            CompletableFuture<NativeCacheResponseHandle> future) {}
}
