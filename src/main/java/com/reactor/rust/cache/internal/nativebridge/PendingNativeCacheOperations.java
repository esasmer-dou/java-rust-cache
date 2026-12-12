package com.reactor.rust.cache.internal.nativebridge;

import com.reactor.rust.cache.api.NativeCacheResponseHandle;
import com.reactor.rust.cache.core.RedisCacheException;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;

final class PendingNativeCacheOperations {

    private static final int SLOT_COUNT = 4096;
    private static final int SLOT_MASK = SLOT_COUNT - 1;

    private final AtomicLong callbackIds = new AtomicLong(1);
    private final AtomicReferenceArray<Pending<?>> fastSlots = new AtomicReferenceArray<>(SLOT_COUNT);
    private final ConcurrentHashMap<Long, Pending<?>> overflow = new ConcurrentHashMap<>();
    private final AtomicInteger activeCount = new AtomicInteger();

    PendingBytes beginBytes(int clientId) {
        long callbackId = nextCallbackId();
        CompletableFuture<byte[]> future = new CompletableFuture<>();
        putPending(new Pending<>(callbackId, clientId, future));
        return new PendingBytes(callbackId, future);
    }

    PendingNativeJson beginNativeJson(int clientId) {
        long callbackId = nextCallbackId();
        CompletableFuture<NativeCacheResponseHandle> future = new CompletableFuture<>();
        putPending(new Pending<>(callbackId, clientId, future));
        return new PendingNativeJson(callbackId, future);
    }

    void accepted(long callbackId, CompletableFuture<?> future, int timeoutMs) {
        long guardTimeoutMs = Math.max(1L, timeoutMs) + 1_000L;
        future.orTimeout(guardTimeoutMs, TimeUnit.MILLISECONDS)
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
        Pending<?> operation = removePending(callbackId);
        if (operation == null) {
            return false;
        }
        if (errorMessage == null) {
            return ((CompletableFuture<byte[]>) operation.future()).complete(value);
        }
        return operation.future().completeExceptionally(new RedisCacheException(errorMessage));
    }

    @SuppressWarnings("unchecked")
    boolean completeNativeJson(long callbackId, int nativeId, String errorMessage) {
        Pending<?> operation = removePending(callbackId);
        if (operation == null) {
            return false;
        }
        if (errorMessage != null) {
            return operation.future().completeExceptionally(new RedisCacheException(errorMessage));
        }
        NativeCacheResponseHandle handle = nativeId > 0
                ? new NativeCacheResponseHandle(nativeId)
                : null;
        return ((CompletableFuture<NativeCacheResponseHandle>) operation.future()).complete(handle);
    }

    void closeClient(int clientId) {
        RedisCacheException error = new RedisCacheException("Native Redis client was closed");
        for (int i = 0; i < SLOT_COUNT; i++) {
            Pending<?> operation = fastSlots.get(i);
            if (operation != null && operation.clientId() == clientId
                    && fastSlots.compareAndSet(i, operation, null)) {
                activeCount.decrementAndGet();
                operation.future().completeExceptionally(error);
            }
        }
        if (!overflow.isEmpty()) {
            for (var entry : overflow.entrySet()) {
                Pending<?> operation = entry.getValue();
                if (operation.clientId() == clientId && overflow.remove(entry.getKey(), operation)) {
                    activeCount.decrementAndGet();
                    operation.future().completeExceptionally(error);
                }
            }
        }
    }

    int size() {
        return activeCount.get();
    }

    private void putPending(Pending<?> entry) {
        int slot = (int) (entry.callbackId() & SLOT_MASK);
        if (fastSlots.compareAndSet(slot, null, entry)) {
            activeCount.incrementAndGet();
            return;
        }
        overflow.put(entry.callbackId(), entry);
        activeCount.incrementAndGet();
    }

    private Pending<?> removePending(long callbackId) {
        int slot = (int) (callbackId & SLOT_MASK);
        Pending<?> existing = fastSlots.get(slot);
        if (existing != null && existing.callbackId() == callbackId
                && fastSlots.compareAndSet(slot, existing, null)) {
            activeCount.decrementAndGet();
            return existing;
        }
        Pending<?> removed = overflow.remove(callbackId);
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

    record PendingBytes(long callbackId, CompletableFuture<byte[]> future) {}

    record PendingNativeJson(
            long callbackId,
            CompletableFuture<NativeCacheResponseHandle> future) {}

    private record Pending<T>(long callbackId, int clientId, CompletableFuture<T> future) {}
}
