package com.reactor.rust.cache.versioned;

import com.reactor.rust.cache.api.CacheReadResult;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Per-request allocation budget gate (bytes/req) for L1 versioned cache hits.
 */
class CacheHotPathAllocationBudgetTest {

    private static final boolean REQUIRE_FINE_ACCOUNTING =
            Boolean.getBoolean("reactor.test.require-fine-allocation");
    private static volatile Object controlSink;

    @Test
    void l1VersionedCacheHitStaysWithinPerRequestAllocationBudget() {
        ThreadMXBean bean = requireQualifiedCounter();
        long tid = Thread.currentThread().threadId();

        byte[] payload = "{\"id\":42,\"status\":\"READY\"}".getBytes(StandardCharsets.UTF_8);
        VersionedRedisSource source = new VersionedRedisSource() {
            @Override
            public Optional<String> getString(String key) {
                return Optional.of("1000-1");
            }

            @Override
            public CacheReadResult getVersionedJson(String key, String prefix, String id) {
                return CacheReadResult.hit(payload);
            }

            @Override
            public CompletableFuture<Optional<String>> getStringAsync(String key) {
                return CompletableFuture.completedFuture(Optional.of("1000-1"));
            }

            @Override
            public CompletableFuture<CacheReadResult> getVersionedJsonAsync(String key, String prefix, String id) {
                return CompletableFuture.completedFuture(CacheReadResult.hit(payload));
            }
        };

        try (var reader = new L1VersionedJsonCacheReader(
                source, "ns", 60_000, CacheFreshness.DISABLED,
                VersionedL1CacheTest.options(128, 0), Clock.systemUTC())) {
            for (int i = 0; i < 2_000; i++) {
                reader.getById(42L);
            }

            final int iterations = 5_000;
            long before = bean.getThreadAllocatedBytes(tid);
            long totalLen = 0;
            for (int i = 0; i < iterations; i++) {
                CacheReadResult result = reader.getById(42L);
                totalLen += result.bytes().length;
            }
            long allocated = bean.getThreadAllocatedBytes(tid) - before;
            double bytesPerReq = (double) allocated / iterations;
            System.out.printf(
                    "Cache L1 hit allocation gate: iterations=%d allocatedBytes=%d bytesPerReq=%.2f budgetBytesPerReq=256.0%n",
                    iterations, allocated, bytesPerReq);

            assertEquals((long) iterations * payload.length, totalLen);
            assertTrue(allocated >= 0 && allocated <= iterations * 256L,
                    "L1 cache hit allocated " + bytesPerReq + " bytes/req (budget 256 bytes/req)");
        }
    }

    private static ThreadMXBean requireQualifiedCounter() {
        var platform = ManagementFactory.getThreadMXBean();
        require(platform instanceof ThreadMXBean, "ThreadMXBean unavailable");
        ThreadMXBean bean = (ThreadMXBean) platform;
        require(bean.isThreadAllocatedMemorySupported(), "Thread allocation accounting unsupported");
        if (!bean.isThreadAllocatedMemoryEnabled()) {
            bean.setThreadAllocatedMemoryEnabled(true);
        }
        long tid = Thread.currentThread().threadId();
        Object[] escape = new Object[100];
        controlSink = escape;
        try {
            for (int w = 0; w < 10; w++) {
                for (int i = 0; i < escape.length; i++) escape[i] = new byte[32];
            }
            for (int b = 0; b < 6; b++) {
                long before = bean.getThreadAllocatedBytes(tid);
                for (int i = 0; i < escape.length; i++) escape[i] = new byte[32];
                long delta = bean.getThreadAllocatedBytes(tid) - before;
                require(delta >= 4_000 && delta <= 6_400,
                        "Fine allocation accounting unavailable (sample=" + delta + ")");
            }
        } finally {
            controlSink = null;
        }
        return bean;
    }

    private static void require(boolean condition, String message) {
        if (REQUIRE_FINE_ACCOUNTING) {
            assertTrue(condition, message);
        } else {
            assumeTrue(condition, message);
        }
    }
}
