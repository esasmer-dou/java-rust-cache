package com.reactor.rust.cache.core;

import com.reactor.rust.cache.config.RustCacheConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "reactor.cache.redis.integration", matches = "true")
class SnapshotBatchLiveTest {
    private RustCache cache() {
        return cache(true);
    }

    private RustCache cache(boolean owned) {
        return RustCaches.create(RustCacheConfig.builder().host(System.getProperty("reactor.cache.redis.integration.host", "127.0.0.1"))
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).snapshotBatchEnabled(owned).build());
    }

    @Test void storageSelectionPreservesAllEntryKindsAndFailurePoisoning() {
        byte[] json = "{\"name\":\"\u00c7a\u011fr\u0131\",\"state\":null}".getBytes(StandardCharsets.UTF_8);
        for (boolean owned : new boolean[]{false, true}) {
            try (RustCache cache = cache(owned)) {
                String ns = "entry-writer-" + UUID.randomUUID();
                var writer = cache.versionedJsonWriter(ns, 2);
                var result = writer.refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> {
                    snapshot.putById(Long.MIN_VALUE, json);
                    snapshot.putIndex("segment", " A:B ", json);
                    snapshot.putMeta(json);
                });
                assertTrue(result.published());
                assertEquals(4, result.writtenKeys());
                String prefix = ns + ":v:" + result.version();
                assertArrayEquals(json, cache.getBytes(prefix + ":id:" + Long.MIN_VALUE));
                assertArrayEquals(json, cache.getBytes(prefix + ":idx:segment:A%3AB"));
                assertArrayEquals(json, cache.getBytes(prefix + ":meta"));
                assertTrue(cache.ttlMillis(prefix + ":meta") > 0);
                String pointer = cache.getString(ns + ":current");
                for (int invalid = 0; invalid < 3; invalid++) {
                    int kind = invalid;
                    assertThrows(RedisCacheException.class, () -> writer.refreshSnapshotWithLock(ns, 30000, 60000,
                            snapshot -> {
                                assertThrows(RuntimeException.class, () -> {
                                    switch (kind) {
                                        case 0 -> snapshot.putById(1, null);
                                        case 1 -> snapshot.putIndex(" ", "value", json);
                                        default -> snapshot.putMeta((byte[]) null);
                                    }
                                });
                                assertThrows(RedisCacheException.class, () -> snapshot.putById(2, json));
                            }));
                    assertEquals(pointer, cache.getString(ns + ":current"));
                    assertNull(cache.getString("lock:" + ns));
                }
            }
        }
    }

    @Test void featureIsOnUnlessExplicitlyDisabled() {
        assertTrue(RustCacheConfig.builder().build().snapshotBatchEnabled());
        var values = new java.util.Properties();
        assertTrue(RustCacheConfig.fromProperties(values).snapshotBatchEnabled());
        values.setProperty("reactor.cache.redis.snapshot-batch-enabled", "false");
        assertFalse(RustCacheConfig.fromProperties(values).snapshotBatchEnabled());
        values.setProperty("reactor.cache.redis.snapshot-batch-enabled", "perhaps");
        assertThrows(IllegalArgumentException.class, () -> RustCacheConfig.fromProperties(values));
    }

    @Test void publishesInTwoCallsAndPreservesWireKeysAndTtl() {
        try (RustCache cache = cache()) {
            assertTrue(cache.supportsSnapshotBatch());
            String ns = "snap-" + UUID.randomUUID();
            cache.resetMetrics();
            var result = cache.versionedJsonWriter(ns).refreshSnapshotWithLock(ns, 30000, 60000,
                    snapshot -> snapshot.putMeta("{\"name\":\"Çağrı\"}"));
            assertTrue(result.published());
            assertEquals(2, result.writtenKeys());
            assertTrue(cache.metricsJson().contains("\"write_calls\":2"), cache.metricsJson());
            assertEquals("1|" + result.version(), cache.getString(ns + ":current"));
            assertEquals("{\"name\":\"Çağrı\"}", cache.getString(ns + ":v:" + result.version() + ":meta"));
            assertTrue(cache.ttlMillis(ns + ":current") > 0);
            assertNull(cache.getString("lock:" + ns));
        }
    }

    @Test void refusesLostLeaseAndDoesNotDeleteAnotherOwner() {
        try (RustCache cache = cache()) {
            String ns = "snap-" + UUID.randomUUID();
            assertThrows(RedisCacheException.class, () -> cache.versionedJsonWriter(ns)
                    .refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> {
                        snapshot.putMeta("{}");
                        cache.setString("lock:" + ns, "new-owner", 30000);
                    }));
            assertNull(cache.getString(ns + ":current"));
            assertEquals("new-owner", cache.getString("lock:" + ns));
        }
    }

    @Test void checksFencesAboveDoublePrecisionAndRetainsOldPointerOnFailure() {
        try (RustCache cache = cache()) {
            String ns = "snap-" + UUID.randomUUID();
            cache.setString(ns + ":fence-sequence", "9007199254740992", 0);
            cache.setString(ns + ":current", "9007199254740994|newer", 60000);
            assertThrows(RedisCacheException.class, () -> cache.versionedJsonWriter(ns)
                    .refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> snapshot.putMeta("{}")));
            assertEquals("9007199254740994|newer", cache.getString(ns + ":current"));
            assertNull(cache.getString("lock:" + ns));
        }
    }

    @Test void boundedFullBatchesAndCallbackFailureReleaseTheLease() {
        try (RustCache cache = cache()) {
            String ns = "snap-" + UUID.randomUUID();
            var writer = cache.versionedJsonWriter(ns, 2);
            var result = writer.refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> {
                for (int i = 0; i < 5; i++) snapshot.putById(i, "{}".getBytes(StandardCharsets.UTF_8));
            });
            assertEquals(6, result.writtenKeys());
            assertThrows(RedisCacheException.class, () -> writer.refreshSnapshotWithLock(ns, 30000, 60000,
                    snapshot -> { throw new IllegalStateException("DB failed"); }));
            assertEquals("1|" + result.version(), cache.getString(ns + ":current"));
            assertNull(cache.getString("lock:" + ns));
            try (var held = cache.locks().tryAcquire(ns, 30000)) {
                assertNotNull(held);
                assertTrue(writer.refreshSnapshotWithLock(ns, 30000, 60000,
                        snapshot -> fail("must not run while another replica owns lease")).skippedLocked());
            }
        }
    }

    @Test void caughtOversizedRecordDoesNotFlushPublishOrKeepTheLease() {
        try (RustCache cache = cache()) {
            String ns = "snap-" + UUID.randomUUID();
            var writer = cache.versionedJsonWriter(ns, 256);
            var previous = writer.refreshSnapshotWithLock(ns, 30000, 60000,
                    snapshot -> snapshot.putMeta("{\"state\":\"previous\"}"));
            String pointer = cache.getString(ns + ":current");
            var rejectedVersion = new java.util.concurrent.atomic.AtomicReference<String>();
            byte[] oversized = new byte[1_048_576];
            assertThrows(RedisCacheException.class, () -> writer.refreshSnapshotWithLock(ns, 30000, 60000,
                    snapshot -> {
                        rejectedVersion.set(snapshot.version());
                        snapshot.putById(1, "{}".getBytes(StandardCharsets.UTF_8));
                        var error = assertThrows(RedisCacheException.class, () -> snapshot.putById(2, oversized));
                        assertTrue(error.getMessage().contains("batch byte bound"), error.getMessage());
                        assertNull(cache.getBytes(ns + ":v:" + snapshot.version() + ":id:1"));
                        assertEquals(pointer, cache.getString(ns + ":current"));
                    }));
            assertTrue(previous.published());
            assertEquals(pointer, cache.getString(ns + ":current"));
            assertNull(cache.getBytes(ns + ":v:" + rejectedVersion.get() + ":id:1"));
            assertNull(cache.getBytes(ns + ":v:" + rejectedVersion.get() + ":id:2"));
            assertNull(cache.getString("lock:" + ns));
            var recovered = writer.refreshSnapshotWithLock(ns, 30000, 60000,
                    snapshot -> snapshot.putMeta("{\"state\":\"recovered\"}"));
            assertTrue(recovered.published());
            assertNotEquals(pointer, cache.getString(ns + ":current"));
        }
    }

    @Test void largeValuesFlushBeforeTheRecordCountLimit() {
        try (RustCache cache = cache()) {
            String ns = "snap-" + UUID.randomUUID();
            byte[] json = ("\"" + "x".repeat(600_000) + "\"").getBytes(StandardCharsets.UTF_8);
            var result = cache.versionedJsonWriter(ns, 256).refreshSnapshotWithLock(ns, 30000, 60000,
                    snapshot -> {
                        snapshot.putById(1, json);
                        snapshot.putById(2, json);
                        assertArrayEquals(json, cache.getBytes(ns + ":v:" + snapshot.version() + ":id:1"));
                        assertNull(cache.getBytes(ns + ":v:" + snapshot.version() + ":id:2"));
                        assertNull(cache.getString(ns + ":current"));
                    });
            assertTrue(result.published());
            assertEquals(3, result.writtenKeys());
            assertArrayEquals(json, cache.getBytes(ns + ":v:" + result.version() + ":id:2"));
            assertTrue(cache.ttlMillis(ns + ":current") > 0);
        }
    }
}
