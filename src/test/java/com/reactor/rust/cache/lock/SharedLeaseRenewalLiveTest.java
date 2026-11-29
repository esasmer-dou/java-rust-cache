package com.reactor.rust.cache.lock;

import com.reactor.rust.cache.config.RustCacheConfig;
import com.reactor.rust.cache.core.RustCache;
import com.reactor.rust.cache.core.RustCaches;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "reactor.cache.redis.integration", matches = "true")
class SharedLeaseRenewalLiveTest {
    private RustCache cache() {
        return RustCaches.create(RustCacheConfig.builder().host(
                        System.getProperty("reactor.cache.redis.integration.host", "127.0.0.1"))
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379))
                .snapshotBatchEnabled(true).build());
    }

    @Test void shortSnapshotJobsLeaveNoIdleRenewalTask() {
        try (var cache = cache()) {
            String namespace = "shared-renew-" + UUID.randomUUID();
            for (int i = 0; i < 100; i++) {
                assertTrue(cache.versionedJsonWriter(namespace).refreshSnapshotWithLock(
                        namespace, 30_000, 60_000, snapshot -> snapshot.putMeta("{}")).published());
            }
            assertEquals(Long.MAX_VALUE, cache.locks().sharedIntervalMillisForTest());
            assertNull(cache.getString("lock:" + namespace));
        }
    }

    @Test void shortLeaseCompletionRestoresLongLeaseCadenceAndThenStops() {
        try (var cache = cache()) {
            String prefix = "idle-renew-" + UUID.randomUUID();
            assertTrue(cache.locks().runOnceChecked(prefix + "-long", 30_000, longLease -> {
                assertEquals(10_000, cache.locks().sharedIntervalMillisForTest());
                assertTrue(cache.locks().runOnce(prefix + "-short", 600, () ->
                        assertEquals(200, cache.locks().sharedIntervalMillisForTest())));
                assertEquals(10_000, cache.locks().sharedIntervalMillisForTest());
            }));
            assertEquals(Long.MAX_VALUE, cache.locks().sharedIntervalMillisForTest());
            assertTrue(cache.locks().runOnce(prefix + "-later", 60_000, () ->
                    assertEquals(20_000, cache.locks().sharedIntervalMillisForTest())));
            assertEquals(Long.MAX_VALUE, cache.locks().sharedIntervalMillisForTest());
        }
    }

    @Test void sharedTickNeverRenewsANewLeaseBeforeItsOwnDueTime() {
        try (var cache = cache(); var lease = cache.locks().tryAcquire("due-" + UUID.randomUUID(), 30_000)) {
            assertNotNull(lease);
            long before = System.nanoTime();
            lease.scheduleRenewal(30_000);
            assertFalse(lease.renewIfDue(before + java.util.concurrent.TimeUnit.SECONDS.toNanos(9)),
                    "A tick must not consume the next tick's 10-second lead time");
            assertTrue(lease.renewIfDue(System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(11)));
            assertFalse(lease.renewIfDue(System.nanoTime()), "Renewal must move its deadline forward");
        }
    }

    @Test void longProtectedWorkStillRenewsAndReleasesItsLease() {
        try (var cache = cache(); var competitor = cache()) {
            String name = "long-renew-" + UUID.randomUUID();
            assertTrue(cache.locks().runOnceChecked(name, 600, lease -> {
                Thread.sleep(1_500);
                lease.ensureValid();
                try (var stolen = competitor.locks().tryAcquire(name, 600)) {
                    assertNull(stolen, "The protected job must still own the renewed lease");
                }
            }));
            assertNull(cache.getString("lock:" + name));
        }
    }

    @Test void idleRenewerRetiresRestartsAndTerminatesOnClose() throws InterruptedException {
        String rawName = "idle-raw-" + UUID.randomUUID();
        try (var cache = cache(); var competitor = cache();
             var raw = cache.locks().tryAcquire(rawName, 120_000)) {
            assertNotNull(raw);
            RustCacheLocks locks = cache.locks();
            String name = "idle-retire-" + UUID.randomUUID();
            assertTrue(locks.runOnce(name, 30_000, () -> {}));
            assertEquals(1, locks.renewalPoolSizeForTest(), "The short job must create the renewer");
            assertEquals(0, locks.renewalQueueSizeForTest(), "Cancelled renewal must leave no queued task");
            assertTrue(locks.renewalAllowsCoreTimeoutForTest(),
                    "A raw lock without scheduled renewal must not retain the worker");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(35);
            while (locks.renewalPoolSizeForTest() != 0 && System.nanoTime() - deadline < 0) {
                Thread.sleep(50);
            }
            assertEquals(0, locks.renewalPoolSizeForTest(), "Idle renewer must retire within 35 seconds");
            raw.ensureValid();
            try (var stolen = competitor.locks().tryAcquire(rawName, 120_000)) {
                assertNull(stolen, "Worker retirement must leave the raw lease owned");
            }
            assertTrue(locks.runOnceChecked(name, 600, lease -> {
                assertEquals(1, locks.renewalPoolSizeForTest());
                assertFalse(locks.renewalAllowsCoreTimeoutForTest());
                Thread.sleep(1_500);
                lease.ensureValid();
                try (var stolen = competitor.locks().tryAcquire(name, 600)) {
                    assertNull(stolen, "Restarted renewer must retain the protected lease");
                }
            }));
            String tinyName = name + "-tiny";
            assertTrue(locks.runOnceChecked(tinyName, 299, lease -> {
                try (var trigger = locks.tryAcquire(name + "-refresh", 30_000)) {
                    assertNotNull(trigger);
                }
                assertTrue(locks.renewalAllowsCoreTimeoutForTest(),
                        "Tiny renewals remain safe when raw-lock removal enables timeout");
                Thread.sleep(900);
                lease.ensureValid();
                try (var stolen = competitor.locks().tryAcquire(tinyName, 299)) {
                    assertNull(stolen, "Timeout-enabled tiny renewal must retain the protected lease");
                }
            }));
            assertEquals(0, locks.renewalQueueSizeForTest());
            assertNull(cache.getString("lock:" + name));
            locks.close();
            assertTrue(locks.awaitRenewalTerminationForTest(5, TimeUnit.SECONDS));
            assertEquals(0, locks.renewalPoolSizeForTest());
            assertFalse(raw.isValid(), "Manager close must also close raw handles");
            assertNull(cache.getString("lock:" + rawName));
        }
    }

    @Test void activeLongDelayDoesNotEnableKeepAlivePolling() {
        try (var cache = cache(); var competitor = cache()) {
            RustCacheLocks locks = cache.locks();
            String name = "long-delay-" + UUID.randomUUID();
            assertTrue(locks.runOnceChecked(name, 120_000, lease -> {
                assertEquals(40_000, locks.sharedIntervalMillisForTest());
                assertEquals(1, locks.renewalQueueSizeForTest());
                assertEquals(1, locks.renewalPoolSizeForTest());
                assertFalse(locks.renewalAllowsCoreTimeoutForTest(),
                        "A renewal beyond the 30-second keep-alive must use an untimed queue wait");
                lease.ensureValid();
                try (var stolen = competitor.locks().tryAcquire(name, 120_000)) {
                    assertNull(stolen);
                }
            }));
            assertEquals(0, locks.renewalQueueSizeForTest());
            assertTrue(locks.renewalAllowsCoreTimeoutForTest());
        }
    }

    @Test void shorterLeaseDoesNotWaitForAnEarlierLongLeaseInterval() {
        try (var cache = cache(); var competitor = cache()) {
            String prefix = "mixed-renew-" + UUID.randomUUID();
            assertTrue(cache.locks().runOnce(prefix + "-long", 30_000, () -> {}));
            assertTrue(cache.locks().runOnceChecked(prefix + "-short", 600, lease -> {
                Thread.sleep(1_500);
                lease.ensureValid();
                try (var stolen = competitor.locks().tryAcquire(prefix + "-short", 600)) {
                    assertNull(stolen);
                }
            }));
            assertEquals(2, cache.locks().renewalSchedulesForTest());
        }
    }
}
