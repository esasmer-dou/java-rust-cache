package com.reactor.rust.cache.projection;

import com.reactor.rust.cache.config.RustCacheConfig;
import com.reactor.rust.cache.core.RustCaches;
import com.reactor.rust.cache.api.CacheReadResult;
import com.reactor.rust.cache.api.CacheReadSnapshot;
import com.reactor.rust.cache.versioned.CacheFreshness;
import com.reactor.rust.cache.versioned.VersionedL1Cache;
import com.reactor.rust.cache.versioned.VersionedJsonCacheReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "reactor.cache.redis.integration", matches = "true")
class ConfiguredJsonProjectionReadersLiveTest {
    private static final Pattern CALLS = Pattern.compile("\"calls\":(\\d+)");

    @Test
    void deferredBindingsKeepRemoteIoOutOfPreparationAndReleaseL1Borrows() {
        var config = RustCacheConfig.builder().host(System.getProperty("reactor.cache.redis.integration.host", "127.0.0.1"))
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).build();
        String ns = "deferred-it-" + UUID.randomUUID();
        byte[] body = "{\"city\":\"\u0130stanbul\"}".getBytes(StandardCharsets.UTF_8);
        try (var cache = RustCaches.create(config)) {
            cache.setString(ns + ":current", "1000-1", 60000);
            cache.setBytes(ns + ":v:1000-1:id:1", body, 60000);
            cache.setBytes(ns + ":v:1000-1:idx:segment:standard", body, 60000);
            cache.setBytes(ns + ":v:1000-1:meta", body, 60000);
            for (boolean l1 : new boolean[]{false, true}) {
                var setting = new CacheReaderProjectionSettings("detail", ns, CacheFreshness.DISABLED);
                try (var readers = ConfiguredJsonProjectionReaders.create(cache, List.of(new L1ProjectionSettings(setting,
                        l1 ? new VersionedL1Cache.Options(16, 256, 32, 60000, 16384) : null)), 60000)) {
                    var detail = readers.bind(() -> "detail");
                    assertArrayEquals(body, detail.getById(1).bytes());
                    assertArrayEquals(body, detail.getMeta().bytes());
                    assertArrayEquals(body, detail.bind(() -> "segment").get("standard").bytes());
                    long before = calls(cache.metricsJson());
                    try (var id = detail.prepareById(1); var meta = detail.prepareMeta();
                         var index = detail.bind(() -> "segment").prepare("standard")) {
                        assertEquals(l1, id.isReady());
                        assertEquals(l1, meta.isReady());
                        assertEquals(l1, index.isReady());
                        assertEquals(before, calls(cache.metricsJson()), "Preparation must not start a remote payload GET");
                        if (l1) {
                            var snapshot = (CacheReadSnapshot) id.takeValue();
                            var out = java.nio.ByteBuffer.allocate(body.length);
                            assertEquals(body.length, snapshot.writeTo(out, 0));
                            assertArrayEquals(body, out.array());
                            snapshot.close();
                        }
                    }
                    try (var missing = readers.bind(() -> "absent").prepareById(1)) {
                        assertTrue(missing.isReady());
                        assertTrue(((CacheReadResult) missing.takeValue()).isCacheNotReady());
                    }
                }
            }
        }
    }

    @Test
    void asyncBindingsPreserveRemoteAndL1PayloadsMissingAndVersionInvalidation() throws Exception {
        var config = RustCacheConfig.builder().host(System.getProperty("reactor.cache.redis.integration.host", "127.0.0.1"))
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).build();
        String ns = "async-it-" + UUID.randomUUID();
        byte[] body = "{\"name\":\"\u0130pek \u015eahin\"}".getBytes(StandardCharsets.UTF_8);
        try (var cache = RustCaches.create(config)) {
            cache.setString(ns + ":current", "1000-1", 60000);
            cache.setBytes(ns + ":v:1000-1:id:1", body, 60000);
            cache.setBytes(ns + ":v:1000-1:idx:segment:standard", body, 60000);
            cache.setBytes(ns + ":v:1000-1:meta", body, 60000);
            for (boolean l1 : new boolean[]{false, true}) {
                var setting = new CacheReaderProjectionSettings("detail", ns, CacheFreshness.DISABLED);
                try (var readers = ConfiguredJsonProjectionReaders.create(cache, List.of(new L1ProjectionSettings(setting,
                        l1 ? new VersionedL1Cache.Options(4, 256, 32, 60000, 16384) : null)), 60000)) {
                    var detail = readers.bind(() -> "detail");
                    assertArrayEquals(body, detail.getByIdAsync(1).get(5, java.util.concurrent.TimeUnit.SECONDS).bytes());
                    assertArrayEquals(body, detail.bind(() -> "segment").getAsync("standard").get(5, java.util.concurrent.TimeUnit.SECONDS).bytes());
                    assertArrayEquals(body, detail.getMetaAsync().get(5, java.util.concurrent.TimeUnit.SECONDS).bytes());
                    assertTrue(detail.getByIdAsync(2).get(5, java.util.concurrent.TimeUnit.SECONDS).isMiss());
                    assertTrue(readers.bind(() -> "missing").getByIdAsync(1).join().isCacheNotReady());
                    assertArrayEquals(detail.getById(1).bytes(), detail.getByIdAsync(1).join().bytes());
                }
            }
            var uncached = VersionedJsonCacheReader.create(cache, ns, 0);
            assertArrayEquals(body, uncached.getByIdAsync(1).get(5, java.util.concurrent.TimeUnit.SECONDS).bytes());
            cache.setString(ns + ":current", "2000-2", 60000);
            assertTrue(uncached.getByIdAsync(1).get(5, java.util.concurrent.TimeUnit.SECONDS).isMiss());
            cache.delete(ns + ":current");
            assertTrue(uncached.getMetaAsync().get(5, java.util.concurrent.TimeUnit.SECONDS).isCacheNotReady());
        }
    }

    @Test
    void idReadsNeverCachePayloadsOrConfuseIdsAndVersionChanges() {
        var config = RustCacheConfig.builder()
                .host(System.getProperty("reactor.cache.redis.integration.host", "127.0.0.1"))
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).build();
        String ns = "key-id-it-" + UUID.randomUUID();
        try (var cache = RustCaches.create(config)) {
            cache.setString(ns + ":current", "1|1000-1", 60000);
            var reader = VersionedJsonCacheReader.create(cache, ns, 60000);
            for (long id : new long[]{1, 2, -1, Long.MIN_VALUE, Long.MAX_VALUE, 1}) {
                String key = ns + ":v:1000-1:id:" + id;
                cache.setBytes(key, new byte[]{1}, 60000);
                assertArrayEquals(new byte[]{1}, reader.getById(id).bytes());
                cache.setBytes(key, new byte[]{2}, 60000);
                assertArrayEquals(new byte[]{2}, reader.getById(id).bytes());
            }
            cache.setString(ns + ":current", "2|2000-2", 60000);
            cache.setBytes(ns + ":v:2000-2:id:1", new byte[]{3}, 60000);
            reader.invalidateVersionCache();
            assertArrayEquals(new byte[]{3}, reader.getById(1).bytes());
            assertTrue(reader.getById(2).isMiss());
        }
    }

    @Test
    void boundIndexReadsPreserveEscapingValidationAndVersionFences() {
        var config = RustCacheConfig.builder()
                .host(System.getProperty("reactor.cache.redis.integration.host", "127.0.0.1"))
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).build();
        String ns = "key-index-it-" + UUID.randomUUID();
        try (var cache = RustCaches.create(config)) {
            cache.setString(ns + ":current", "1|1000-1", 60000);
            var reader = VersionedJsonCacheReader.create(cache, ns, 60000);
            var index = reader.bindIndex("segment");
            String[][] entries = {{"retail", "retail"}, {"a b", "a%20b"},
                    {"a%20b", "a%2520b"}, {"\u0130", "%C4%B0"}, {" retail ", "retail"}};
            for (int i = 0; i < entries.length; i++) {
                String key = ns + ":v:1000-1:idx:segment:" + entries[i][1];
                cache.setBytes(key, new byte[]{(byte) i}, 60000);
                assertArrayEquals(new byte[]{(byte) i}, index.get(entries[i][0]).bytes());
                cache.setBytes(key, new byte[]{(byte) (i + 10)}, 60000);
                assertArrayEquals(new byte[]{(byte) (i + 10)}, index.get(entries[i][0]).bytes());
            }
            assertThrows(IllegalArgumentException.class, () -> index.get(null));
            assertThrows(IllegalArgumentException.class, () -> index.get(""));
            assertThrows(IllegalArgumentException.class, () -> index.get("x".repeat(257)));
            cache.setString(ns + ":current", "2|2000-2", 60000);
            cache.setBytes(ns + ":v:2000-2:idx:segment:retail", new byte[]{99}, 60000);
            reader.invalidateVersionCache();
            assertArrayEquals(new byte[]{99}, index.get("retail").bytes());
            assertTrue(index.get("a b").isMiss());
        }
    }

    @Test
    void genericBoundIndexesKeepDeferredValidationAndUnboundKeySemantics() {
        var config = RustCacheConfig.builder()
                .host(System.getProperty("reactor.cache.redis.integration.host", "127.0.0.1"))
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).build();
        String ns = "key-generic-it-" + UUID.randomUUID();
        try (var cache = RustCaches.create(config)) {
            var reader = VersionedJsonCacheReader.create(cache, ns, 0);
            var invalid = reader.bindIndex(null);
            assertTrue(invalid.get(null).isCacheNotReady());
            cache.setString(ns + ":current", "1|1000-1", 60000);
            assertThrows(IllegalArgumentException.class, () -> invalid.get("value"));
            String[][] indexes = {{"a b", "a%20b"}, {" a%20b ", "a%2520b"},
                    {"\u0130", "%C4%B0"}, {" segment ", "segment"}};
            var bindings = new VersionedJsonCacheReader.BoundIndex[indexes.length];
            for (int i = 0; i < indexes.length; i++) {
                bindings[i] = reader.bindIndex(indexes[i][0]);
            }
            for (String version : new String[]{"1000-1", "2000-2", "1000-1"}) {
                cache.setString(ns + ":current", "1|" + version, 60000);
                for (int i = 0; i < indexes.length; i++) {
                    var bound = bindings[i];
                    byte[] body = {(byte) i, (byte) version.charAt(0)};
                    cache.setBytes(ns + ":v:" + version + ":idx:" + indexes[i][1] + ":a%20b", body, 60000);
                    assertArrayEquals(body, bound.get("a b").bytes());
                    assertArrayEquals(reader.getIndex(indexes[i][0], "a b").bytes(), bound.get("a b").bytes());
                }
            }
        }
    }

    @Test
    void mixedReadersUseRealRedisButRepeatedL1ReadsAvoidNativeCallsAndCloseOnlyOwnedStorage() {
        var config = RustCacheConfig.builder()
                .host(System.getProperty("reactor.cache.redis.integration.host", "127.0.0.1"))
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).build();
        String ns = "l1-it-" + UUID.randomUUID();
        String version = System.currentTimeMillis() + "-1";
        byte[] body = "{\"name\":\"\u0130pek \u015eahin\",\"nested\":{\"city\":\"\u0130stanbul\"}}"
                .getBytes(StandardCharsets.UTF_8);
        try (var cache = RustCaches.create(config)) {
            cache.setString(ns + ":current", version, 60000);
            cache.setBytes(ns + ":v:" + version + ":id:1", body, 60000);
            cache.setBytes(ns + ":v:" + version + ":idx:segment:standard", body, 60000);
            var base = new CacheReaderProjectionSettings("detail", ns, CacheFreshness.DISABLED);
            var remote = new CacheReaderProjectionSettings("remote", ns, CacheFreshness.DISABLED);
            var options = new VersionedL1Cache.Options(4, 128, 32, 60000, 16384);
            try (var readers = ConfiguredJsonProjectionReaders.create(cache,
                    List.of(new L1ProjectionSettings(base, options), new L1ProjectionSettings(remote, null)), 60000)) {
                var detail = readers.bind(() -> "detail");
                var segment = detail.bind(() -> "segment");
                assertArrayEquals(body, detail.getById(1).bytes());
                assertArrayEquals(body, segment.get("standard").bytes());
                long calls = calls(cache.metricsJson());
                for (int i = 0; i < 1000; i++) {
                    byte[] copy = detail.getById(1).bytes();
                    assertArrayEquals(body, copy); copy[0] = 0;
                    assertArrayEquals(body, segment.get("standard").bytes());
                }
                assertEquals(calls, calls(cache.metricsJson()), "L1 hits must not cross JNI into Redis");
                assertTrue(readers.metricsJson(cache).contains("\"enabled_projections\":1"));
                assertTrue(readers.metricsJson(cache).contains("\"hits\":2000"));
                assertTrue(readers.bind(() -> "optional-missing").getMeta().isCacheNotReady());
                var redisOnly = readers.bind(() -> "remote");
                assertArrayEquals(body, redisOnly.getById(1).bytes());
                long first = calls(cache.metricsJson());
                assertArrayEquals(body, redisOnly.getById(1).bytes());
                assertEquals(first + 1, calls(cache.metricsJson()), "Disabled projection still fetches Redis payload");
                assertInstanceOf(CacheReadResult.class, redisOnly.readById(1));
                assertInstanceOf(CacheReadResult.class, redisOnly.bind(() -> "segment").read("standard"));
                var remoteIndex = redisOnly.bind(() -> "segment");
                assertArrayEquals(body, remoteIndex.get("standard").bytes());
                try (var snapshot = remoteIndex.snapshot("standard")) {
                    assertEquals(body.length, snapshot.length());
                }
                assertEquals(CacheReadResult.Status.CACHE_NOT_READY,
                        readers.bind(() -> "optional-missing").bind(() -> "segment").read(null).status());
                try (var selected = assertInstanceOf(CacheReadSnapshot.class, detail.readById(1))) {
                    assertEquals(1, readers.metricsJson(cache).contains("\"active_borrows\":1") ? 1 : 0);
                    assertEquals(body.length, selected.length());
                }
                try (var selected = assertInstanceOf(CacheReadSnapshot.class, segment.read("standard"))) {
                    assertEquals(body.length, selected.length());
                }
                assertTrue(readers.metricsJson(cache).contains("\"active_borrows\":0"));
                readers.close();
                assertThrows(IllegalStateException.class, () -> detail.getById(1));
                assertEquals(version, cache.getString(ns + ":current"), "Reader must not close shared Redis client");
            }
        }
    }

    @Test
    void remoteBindingsKeepResultSnapshotAndFreshnessSemantics() {
        var config = RustCacheConfig.builder()
                .host(System.getProperty("reactor.cache.redis.integration.host", "127.0.0.1"))
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).build();
        String ns = "bound-remote-it-" + UUID.randomUUID();
        String version = (System.currentTimeMillis() - 120_000) + "-1";
        var strict = new CacheReaderProjectionSettings("strict", ns, new CacheFreshness(60_000, false));
        var serving = new CacheReaderProjectionSettings("serving", ns, new CacheFreshness(60_000, true));
        try (var cache = RustCaches.create(config);
             var readers = ConfiguredJsonProjectionReaders.create(cache, List.of(
                     new L1ProjectionSettings(strict, null), new L1ProjectionSettings(serving, null)), 60_000)) {
            var stale = readers.bind(() -> "strict");
            var available = readers.bind(() -> "serving");
            assertTrue(stale.readById(1).status() == CacheReadResult.Status.CACHE_NOT_READY);
            cache.setString(ns + ":current", "1|" + version, 60_000);
            cache.setBytes(ns + ":v:" + version + ":id:1", new byte[]{1}, 60_000);
            cache.setBytes(ns + ":v:" + version + ":meta", new byte[]{2}, 60_000);
            cache.setBytes(ns + ":v:" + version + ":idx:segment:standard", new byte[]{3}, 60_000);
            assertTrue(stale.getById(1).isStale());
            assertEquals(CacheReadResult.Status.STALE, stale.readById(1).status());
            assertTrue(stale.getMeta().isStale());
            assertEquals(CacheReadResult.Status.STALE, stale.readMeta().status());
            assertEquals(CacheReadResult.Status.STALE, stale.bind(() -> "segment").read(null).status());
            assertArrayEquals(new byte[]{1}, available.getById(1).bytes());
            assertArrayEquals(new byte[]{2}, available.getMeta().bytes());
            assertEquals(CacheReadResult.Status.STALE_HIT, available.readById(1).status());
            assertEquals(CacheReadResult.Status.STALE_HIT, available.readMeta().status());
            var index = available.bind(() -> "segment");
            assertEquals(CacheReadResult.Status.STALE_HIT, index.read("standard").status());
            cache.setBytes(ns + ":v:" + version + ":idx:segment:standard", new byte[]{4}, 60_000);
            assertArrayEquals(new byte[]{4}, index.get("standard").bytes());
            try (var snapshot = index.snapshot("standard")) {
                assertEquals(CacheReadResult.Status.STALE_HIT, snapshot.status());
                assertEquals(1, snapshot.length());
            }
            assertTrue(readers.metricsJson(cache).contains("\"slab_bytes\":0"));
        }
    }

    @Test
    void disabledL1HasNoSlabAndAnObservedNewVersionReplacesIndexPayload() throws Exception {
        var config = RustCacheConfig.builder()
                .host(System.getProperty("reactor.cache.redis.integration.host", "127.0.0.1"))
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).build();
        String ns = "l1-version-it-" + UUID.randomUUID();
        var base = new CacheReaderProjectionSettings("segment", ns, CacheFreshness.DISABLED);
        try (var cache = RustCaches.create(config);
             var disabled = ConfiguredJsonProjectionReaders.create(cache, List.of(new L1ProjectionSettings(base, null)), 10)) {
            assertTrue(disabled.metricsJson(cache).contains("\"slab_bytes\":0"));
            var options = new VersionedL1Cache.Options(2, 64, 32, 60000, 16384);
            try (var enabled = ConfiguredJsonProjectionReaders.create(cache, List.of(new L1ProjectionSettings(base, options)), 10)) {
                var index = enabled.bind(() -> "segment").bind(() -> "segment");
                assertTrue(index.get("standard").isCacheNotReady());
                cache.setBytes(ns + ":v:1000-1:idx:segment:standard", new byte[]{1}, 60000);
                cache.setString(ns + ":current", "1|1000-1", 60000);
                assertArrayEquals(new byte[]{1}, index.get("standard").bytes());
                cache.setBytes(ns + ":v:2000-2:idx:segment:standard", new byte[]{2}, 60000);
                cache.setString(ns + ":current", "2|2000-2", 60000);
                Thread.sleep(30);
                assertArrayEquals(new byte[]{2}, index.get("standard").bytes());
                assertTrue(index.get("unknown").isMiss());
            }
        }
    }

    private static long calls(String metrics) {
        var matcher = CALLS.matcher(metrics);
        assertTrue(matcher.find(), metrics);
        return Long.parseLong(matcher.group(1));
    }
}
