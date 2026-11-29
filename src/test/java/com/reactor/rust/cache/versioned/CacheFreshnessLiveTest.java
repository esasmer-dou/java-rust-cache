package com.reactor.rust.cache.versioned;

import com.reactor.rust.cache.api.CacheReadResult;
import com.reactor.rust.cache.config.RustCacheConfig;
import com.reactor.rust.cache.core.RedisCacheException;
import com.reactor.rust.cache.core.RustCaches;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="reactor.cache.redis.integration", matches="true")
class CacheFreshnessLiveTest {
    @Test void typedJniStringsKeepModifiedUtf8KeysAndBatchReadsExact() {
        var config = RustCacheConfig.builder().host("127.0.0.1")
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).build();
        try (var cache = RustCaches.create(config)) {
            String prefix = "jni-string-" + UUID.randomUUID() + ":";
            String[] suffixes = {"ascii", "\u0130\u0131\u015e\u015f\u011e\u011f\u00dc\u00fc", "\uD83D\uDE80", "embedded\u0000nul", " "};
            String[] keys = new String[suffixes.length];
            byte[][] expected = new byte[suffixes.length][];
            for (int i = 0; i < keys.length; i++) {
                keys[i] = prefix + suffixes[i];
                expected[i] = ("{\"index\":" + i + "}").getBytes(StandardCharsets.UTF_8);
                cache.setBytes(keys[i], expected[i], 60_000);
            }
            for (int repeat = 0; repeat < 16; repeat++) {
                byte[][] actual = cache.mgetBytes(keys);
                assertEquals(expected.length, actual.length);
                for (int i = 0; i < keys.length; i++) {
                    assertArrayEquals(expected[i], actual[i]);
                    assertArrayEquals(expected[i], cache.getBytes(keys[i]));
                }
            }
            assertThrows(IllegalArgumentException.class, () -> cache.getBytes(null));
            assertThrows(IllegalArgumentException.class, () -> cache.getBytes(""));
            assertThrows(IllegalArgumentException.class, () -> cache.mgetBytes(keys[0], null));
            assertNull(cache.getBytes(prefix + "missing"));
        }
    }

    @Test void versionPrefixesPreserveIdLimitsAndRefreshEveryKeyFamily() throws Exception {
        var config = RustCacheConfig.builder().host("127.0.0.1")
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).build();
        try (var cache = RustCaches.create(config)) {
            String namespace = "prefix-" + UUID.randomUUID();
            var reader = VersionedJsonCacheReader.create(cache, namespace, 60_000);
            var bound = reader.bindIndex("segment");
            for (int generation = 1; generation <= 2; generation++) {
                String version = System.currentTimeMillis() + "-" + generation;
                String body = "{\"generation\":" + generation + "}";
                for (long id : new long[]{Long.MIN_VALUE, 0, Long.MAX_VALUE}) {
                    cache.setString(VersionedJsonKeys.idKey(namespace, version, id), body, 60_000);
                }
                cache.setString(VersionedJsonKeys.indexKey(namespace, version, "segment", "TR VIP"), body, 60_000);
                cache.setString(VersionedJsonKeys.metaKey(namespace, version), body, 60_000);
                cache.setString(VersionedJsonKeys.currentKey(namespace), "1|" + version, 60_000);
                reader.invalidateVersionCache();
                for (long id : new long[]{Long.MIN_VALUE, 0, Long.MAX_VALUE}) assertHit(reader.getById(id), body);
                assertHit(reader.getMeta(), body);
                assertHit(reader.getIndex("segment", "TR VIP"), body);
                assertHit(bound.get("TR VIP"), body);
            }
        }
    }

    @Test void concurrentReadersShareOnlyTheVersionFetchNotThePayload() throws Exception {
        var config = RustCacheConfig.builder().host("127.0.0.1").readConnections(16)
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).build();
        try (var cache = RustCaches.create(config)) {
            String namespace = "single-flight-" + UUID.randomUUID();
            var writer = VersionedJsonCacheWriter.create(cache, namespace);
            writer.refreshSnapshot(60_000, snapshot -> snapshot.putMeta("{}"));
            var reader = VersionedJsonCacheReader.create(cache, namespace, 60_000);
            assertHit(reader.getMeta(), "{}");
            reader.invalidateVersionCache();
            cache.resetMetrics();
            var start = new CyclicBarrier(16);
            try (var executor = Executors.newFixedThreadPool(16)) {
                var calls = new java.util.ArrayList<java.util.concurrent.Future<CacheReadResult>>();
                for (int i = 0; i < 16; i++) calls.add(executor.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return reader.getMeta();
                }));
                for (var call : calls) assertHit(call.get(10, TimeUnit.SECONDS), "{}");
            }
            var count = Pattern.compile("\"calls\":(\\d+)").matcher(cache.metricsJson());
            assertTrue(count.find());
            assertEquals(17, Long.parseLong(count.group(1)), "One version GET and sixteen independent payload GETs");
            var uncached = VersionedJsonCacheReader.create(cache, namespace, 0);
            cache.resetMetrics();
            for (int i = 0; i < 3; i++) assertHit(uncached.getMeta(), "{}");
            count = Pattern.compile("\"calls\":(\\d+)").matcher(cache.metricsJson());
            assertTrue(count.find());
            assertEquals(6, Long.parseLong(count.group(1)), "Zero version-cache TTL must fetch the version every time");
        }
    }

    @Test void cachedVersionAndUncachedReaderKeepTheirRefreshSemantics() throws Exception {
        var config = RustCacheConfig.builder().host("127.0.0.1")
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).build();
        try (var cache = RustCaches.create(config)) {
            String namespace = "version-cache-" + UUID.randomUUID();
            var writer = VersionedJsonCacheWriter.create(cache, namespace);
            var cached = VersionedJsonCacheReader.create(cache, namespace, 60_000);
            var uncached = VersionedJsonCacheReader.create(cache, namespace, 0);
            assertEquals(CacheReadResult.Status.CACHE_NOT_READY, cached.getMeta().status());
            assertEquals(CacheReadResult.Status.CACHE_NOT_READY, uncached.getMeta().status());
            writer.refreshSnapshot(60_000, snapshot -> snapshot.putMeta("{\"value\":1}"));
            assertHit(cached.getMeta(), "{\"value\":1}");
            assertHit(uncached.getMeta(), "{\"value\":1}");
            writer.refreshSnapshot(60_000, snapshot -> snapshot.putMeta("{\"value\":2}"));
            assertHit(cached.getMeta(), "{\"value\":1}");
            assertHit(uncached.getMeta(), "{\"value\":2}");
            cached.invalidateVersionCache();
            assertHit(cached.getMeta(), "{\"value\":2}");
        }
    }

    private static void assertHit(CacheReadResult result, String json) {
        assertEquals(CacheReadResult.Status.HIT, result.status());
        assertArrayEquals(json.getBytes(StandardCharsets.UTF_8), result.bytes());
    }

    @Test void boundIndexesPreserveEncodingVersionRefreshAndFailureOrdering() throws Exception {
        var config = RustCacheConfig.builder().host("127.0.0.1")
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).build();
        try (var cache = RustCaches.create(config)) {
            String namespace = "bound-index-" + UUID.randomUUID();
            var writer = VersionedJsonCacheWriter.create(cache, namespace);
            var reader = VersionedJsonCacheReader.create(cache, namespace, 60_000);
            var bound = reader.bindIndex("segment");
            var unicode = reader.bindIndex("b\u00f6lge:x");
            var invalid = reader.bindIndex(null);
            assertTrue(bound.get(null).isCacheNotReady());
            assertTrue(invalid.get(null).isCacheNotReady());
            writer.refreshSnapshot(60_000, snapshot -> {
                snapshot.putIndex("segment", "TR VIP", "{\"value\":1}".getBytes(StandardCharsets.UTF_8));
                snapshot.putIndex("b\u00f6lge:x", "\u0130stanbul", "{\"value\":3}".getBytes(StandardCharsets.UTF_8));
            });
            assertHit(bound.get(" TR VIP "), "{\"value\":1}");
            assertHit(unicode.get("\u0130stanbul"), "{\"value\":3}");
            assertArrayEquals(reader.getIndex("segment", "TR VIP").bytes(), bound.get("TR VIP").bytes());
            assertTrue(bound.get("missing").isMiss());
            assertThrows(IllegalArgumentException.class, () -> bound.get(null));
            assertThrows(IllegalArgumentException.class, () -> invalid.get("value"));
            var genericInvalid = assertThrows(IllegalArgumentException.class,
                    () -> reader.getIndex(null, null));
            var boundInvalid = assertThrows(IllegalArgumentException.class, () -> invalid.get(null));
            assertEquals(genericInvalid.getMessage(), boundInvalid.getMessage());
            writer.refreshSnapshot(60_000, snapshot ->
                    snapshot.putIndex("segment", "TR VIP", "{\"value\":2}".getBytes(StandardCharsets.UTF_8)));
            assertHit(bound.get("TR VIP"), "{\"value\":1}");
            reader.invalidateVersionCache();
            assertHit(bound.get("TR VIP"), "{\"value\":2}");
            cache.close();
            var genericFailure = assertThrows(RedisCacheException.class,
                    () -> reader.getIndex("segment", "TR VIP"));
            var boundFailure = assertThrows(RedisCacheException.class, () -> bound.get("TR VIP"));
            assertEquals(genericFailure.getMessage(), boundFailure.getMessage());
        }
    }

    @Test void boundIndexesKeepIndependentPrefixesAcrossConcurrentCalls() throws Exception {
        var config = RustCacheConfig.builder().host("127.0.0.1").readConnections(16)
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).build();
        try (var cache = RustCaches.create(config)) {
            String namespace = "bound-concurrent-" + UUID.randomUUID();
            var writer = VersionedJsonCacheWriter.create(cache, namespace);
            writer.refreshSnapshot(60_000, snapshot -> {
                snapshot.putIndex("segment", "standard", "{\"index\":1}".getBytes(StandardCharsets.UTF_8));
                snapshot.putIndex("status", "standard", "{\"index\":2}".getBytes(StandardCharsets.UTF_8));
            });
            var reader = VersionedJsonCacheReader.create(cache, namespace, 60_000);
            var segment = reader.bindIndex("segment");
            var status = reader.bindIndex("status");
            assertHit(segment.get("standard"), "{\"index\":1}");
            assertHit(status.get("standard"), "{\"index\":2}");
            cache.resetMetrics();
            var start = new CyclicBarrier(16);
            try (var executor = Executors.newFixedThreadPool(16)) {
                var calls = new java.util.ArrayList<java.util.concurrent.Future<?>>();
                for (int i = 0; i < 16; i++) calls.add(executor.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    for (int read = 0; read < 2; read++) {
                        assertHit(segment.get("standard"), "{\"index\":1}");
                        assertHit(status.get("standard"), "{\"index\":2}");
                    }
                    return null;
                }));
                for (var call : calls) call.get(10, TimeUnit.SECONDS);
            }
            var count = Pattern.compile("\"calls\":(\\d+)").matcher(cache.metricsJson());
            assertTrue(count.find());
            assertEquals(64, Long.parseLong(count.group(1)), "One Redis GET for each independent payload read");
        }
    }

    @Test void boundIndexesKeepStaleChecksBeforeValueValidation() {
        var config = RustCacheConfig.builder().host("127.0.0.1")
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).build();
        try (var cache = RustCaches.create(config)) {
            String namespace = "bound-stale-" + UUID.randomUUID();
            String old = (System.currentTimeMillis() - 120_000) + "-1";
            cache.setString(namespace + ":v:" + old + ":idx:segment:standard", "{}", 60_000);
            cache.setString(namespace + ":current", "1|" + old, 60_000);
            var strict = VersionedJsonCacheReader.create(cache, namespace, 0, new CacheFreshness(60_000, false));
            var stale = VersionedJsonCacheReader.create(cache, namespace, 0, new CacheFreshness(60_000, true));
            assertEquals(CacheReadResult.Status.STALE, strict.bindIndex("segment").get(null).status());
            assertEquals(CacheReadResult.Status.STALE, strict.bindIndex(null).get(null).status());
            assertEquals(CacheReadResult.Status.STALE_HIT, stale.bindIndex("segment").get("standard").status());
        }
    }

    @Test void boundReadsKeepPayloadIdsAndVersionsSeparate() throws Exception {
        var config = RustCacheConfig.builder().host("127.0.0.1").readConnections(8)
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379)).build();
        try (var cache = RustCaches.create(config)) {
            String namespace = "bound-reads-" + UUID.randomUUID();
            var reader = VersionedJsonCacheReader.create(cache, namespace, 60_000);
            var index = reader.bindIndex("segment");
            long[] ids = {Long.MIN_VALUE, 1001, Long.MAX_VALUE};
            String[] values = {"retail", "TR VIP", "\u0130stanbul"};
            for (int generation = 1; generation <= 2; generation++) {
                String version = System.currentTimeMillis() + "-" + generation;
                String prefix = namespace + ":v:" + version;
                for (int i = 0; i < ids.length; i++) {
                    String body = "{\"value\":" + (generation * 10 + i) + "}";
                    cache.setString(VersionedJsonKeys.idKey(namespace, version, ids[i]), body, 60_000);
                    cache.setString(VersionedJsonKeys.indexKey(namespace, version, "segment", values[i]), body, 60_000);
                }
                cache.setString(namespace + ":current", "1|" + version, 60_000);
                reader.invalidateVersionCache();
                String initial = "{\"value\":" + generation * 10 + "}";
                assertHit(reader.getById(ids[0]), initial);
                assertHit(index.get(values[0]), initial);
                cache.setString(prefix + ":id:" + ids[0], "{\"changed\":true}", 60_000);
                cache.setString(prefix + ":idx:segment:retail", "{\"changed\":true}", 60_000);
                cache.resetMetrics();
                int currentGeneration = generation;
                var start = new CyclicBarrier(8);
                try (var executor = Executors.newFixedThreadPool(8)) {
                    var calls = new java.util.ArrayList<java.util.concurrent.Future<?>>();
                    for (int worker = 0; worker < 8; worker++) calls.add(executor.submit(() -> {
                        start.await(10, TimeUnit.SECONDS);
                        for (int repeat = 0; repeat < 3; repeat++) {
                            for (int i = 0; i < ids.length; i++) {
                                String expected = i == 0 ? "{\"changed\":true}"
                                        : "{\"value\":" + (currentGeneration * 10 + i) + "}";
                                assertHit(reader.getById(ids[i]), expected);
                                assertHit(index.get(values[i]), expected);
                            }
                        }
                        return null;
                    }));
                    for (var call : calls) call.get(10, TimeUnit.SECONDS);
                }
                var count = Pattern.compile("\"calls\":(\\d+)").matcher(cache.metricsJson());
                assertTrue(count.find());
                assertEquals(144, Long.parseLong(count.group(1)), "Bound reads must not cache payloads");
                assertHit(index.get(" ".repeat(512) + "retail" + " ".repeat(512)), "{\"changed\":true}");
            }
        }
    }

    @Test void rejectsOldSnapshotsAndNeverPublishesPartialRefresh() throws Exception {
        var config = RustCacheConfig.builder().host("127.0.0.1")
                .port(Integer.getInteger("reactor.cache.redis.integration.port",6379)).build();
        try (var cache = RustCaches.create(config)) {
            String namespace="freshness-"+UUID.randomUUID();
            var reader=VersionedJsonCacheReader.create(cache,namespace,0,new CacheFreshness(60_000,false));
            var staleReader=VersionedJsonCacheReader.create(cache,namespace,0,new CacheFreshness(60_000,true));
            assertEquals(CacheReadResult.Status.CACHE_NOT_READY,reader.getMeta().status());
            String old=(System.currentTimeMillis()-120_000)+"-1";
            cache.setString(namespace+":v:"+old+":meta","{\"ok\":true}",60_000);
            cache.setString(namespace+":current","1|"+old,60_000);
            assertEquals(CacheReadResult.Status.STALE,reader.getMeta().status());
            assertEquals(CacheReadResult.Status.STALE_HIT,staleReader.getMeta().status());
            var writer=VersionedJsonCacheWriter.create(cache,namespace);
            assertThrows(Exception.class,()->writer.refreshSnapshot(60_000,s->{throw new IllegalStateException("failed refresh");}));
            assertEquals("1|"+old,cache.getString(namespace+":current"));
            writer.refreshSnapshot(60_000,s->s.putMeta("{\"ok\":true}"));
            assertEquals(CacheReadResult.Status.HIT,reader.getMeta().status());
        }
    }
}
