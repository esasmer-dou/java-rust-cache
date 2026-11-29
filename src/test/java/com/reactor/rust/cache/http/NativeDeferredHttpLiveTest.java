package com.reactor.rust.cache.http;

import com.reactor.rust.bridge.NativeBridge;
import com.reactor.rust.bridge.RouteDef;
import com.reactor.rust.cache.api.DeferredCacheRead;
import com.reactor.rust.cache.config.RustCacheConfig;
import com.reactor.rust.cache.core.RustCache;
import com.reactor.rust.cache.core.RustCaches;
import com.reactor.rust.cache.versioned.CacheFreshness;
import com.reactor.rust.cache.versioned.VersionedJsonCacheReader;
import com.reactor.rust.http.RawResponse;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.*;

/** Run in a dedicated JVM: NativeBridge installs one callback class per process. */
@EnabledIfSystemProperty(named = "reactor.cache.redis.integration", matches = "true")
public class NativeDeferredHttpLiveTest {
    private static volatile RustCache cache;
    private static volatile String key;
    private static volatile long freshUntil;
    private static volatile boolean serveStale;
    private static volatile int outerStatus = 200;
    private static volatile RawResponse pending;
    private static volatile VersionedJsonCacheReader versioned;
    private static volatile long snapshotId = 7;
    private static volatile boolean index;
    private static volatile boolean meta;
    private static CacheResponses.DeferredPolicy policy;
    private static final AtomicInteger calls = new AtomicInteger();

    @Test
    void realHttpPreservesErrorsFreshnessAndRestartWithoutJavaPayloadDelivery() throws Exception {
        System.setProperty("reactor.native.capabilities", "http,redis");
        System.setProperty("reactor.rust.jni.workers", "1");
        System.setProperty("reactor.rust.runtime.worker-threads", "1");
        NativeBridge.configureRuntimeFromProperties();
        NativeBridge.passNativeBridgeClass(Callbacks.class);
        NativeBridge.registerRoutes(List.of(new RouteDef("GET", "/deferred", 1,
                "java.lang.Void", "java.lang.String", true, false, false, false, false, 0L, 65536L)));
        policy = CacheResponses.deferred("fixture_missing", "fixture_not_ready", true);
        String host = System.getProperty("reactor.cache.redis.integration.host", "127.0.0.1");
        int redisPort = Integer.getInteger("reactor.cache.redis.integration.port", 6379);
        String prefix = "deferred-http-" + UUID.randomUUID();
        byte[] body = "{\"city\":\"\u0130stanbul\",\"name\":\"\u0130pek \u015eahin\"}"
                .getBytes(StandardCharsets.UTF_8);
        try (var client = RustCaches.create(RustCacheConfig.builder().host(host).port(redisPort)
                .readConnections(2).maxReadInflight(8).build())) {
            cache = client;
            client.setBytes(prefix, body, 60000);
            for (int restart = 0; restart < 2; restart++) {
                int port = NativeBridge.startHttpServerAndGetPort(0);
                try {
                    key = prefix; freshUntil = 0; serveStale = false; outerStatus = 200;
                    var hit = request(port);
                    assertEquals(200, hit.status());
                    assertArrayEquals(body, hit.body());
                    assertTrue(hit.headers().contains("application/json; charset=utf-8"));
                    outerStatus = 202;
                    assertEquals(202, request(port).status(), "An explicit non-200 wrapper overrides native success");
                    outerStatus = 200;
                    key = prefix + ":missing";
                    assertEquals(404, request(port).status());
                    outerStatus = 410;
                    assertEquals(410, request(port).status(), "An explicit non-200 wrapper overrides native miss");
                    outerStatus = 200;
                    key = prefix; freshUntil = 1;
                    assertEquals(503, request(port).status());
                    serveStale = true;
                    var stale = request(port);
                    assertEquals(200, stale.status());
                    assertArrayEquals(body, stale.body());
                    assertTrue(stale.headers().contains("x-cache-stale: true"));
                    freshUntil = 0; serveStale = false;
                    key = prefix + ":wrong-type";
                    hashValue(host, redisPort, key);
                    var error = request(port);
                    assertUnavailable(error);
                    key = prefix;
                    assertArrayEquals(body, request(port).body(), "Redis error must not corrupt the next RESP frame");
                    verifyVersionedReads(client, prefix + ":snapshot-" + restart, body, port, host, redisPort);
                } finally {
                    assertTrue(NativeBridge.stopHttpServer());
                }
            }
            assertEquals(50, calls.get(), "Each request must invoke its Java business callback exactly once");
        } finally {
            cache = null;
            versioned = null;
        }
    }

    private static void verifyVersionedReads(RustCache client, String namespace, byte[] body, int port,
                                             String redisHost, int redisPort) throws Exception {
        versioned = VersionedJsonCacheReader.create(client, namespace, 60000);
        // The public reader escapes the colon in this otherwise unreserved fixture namespace.
        String keyNamespace = namespace.replace(":", "%3A");
        try {
            var absent = request(port);
            assertEquals(503, absent.status());
            assertTrue(absent.headers().contains("application/problem+json"));
            assertTrue(new String(absent.body(), StandardCharsets.UTF_8).contains("cache_not_ready"));
            String current = System.currentTimeMillis() + "-one";
            String prefix = keyNamespace + ":v:" + current;
            client.setBytes(prefix + ":id:7", body, 60000);
            client.setBytes(prefix + ":idx:segment:TR%20VIP", body, 60000);
            client.setBytes(prefix + ":meta", body, 60000);
            client.setString(keyNamespace + ":current", "1|" + current, 60000);
            var published = request(port);
            assertEquals(200, published.status(), () -> "Published snapshot: "
                    + new String(published.body(), StandardCharsets.UTF_8));
            assertArrayEquals(body, published.body(), "Missing metadata must not be negatively cached");
            for (long id : new long[]{Long.MIN_VALUE, -1, 0, Long.MAX_VALUE}) {
                byte[] numericBody = ("{\"id\":\"" + id + "\"}").getBytes(StandardCharsets.UTF_8);
                client.setBytes(prefix + ":id:" + id, numericBody, 60000);
                snapshotId = id;
                var numeric = request(port);
                assertEquals(200, numeric.status());
                assertArrayEquals(numericBody, numeric.body());
            }
            snapshotId = 7;
            index = true;
            assertArrayEquals(body, request(port).body());
            index = false; meta = true;
            assertArrayEquals(body, request(port).body());
            meta = false;
            byte[] changed = "{\"generation\":2}".getBytes(StandardCharsets.UTF_8);
            String next = System.currentTimeMillis() + "-two";
            client.setBytes(keyNamespace + ":v:" + next + ":id:7", changed, 60000);
            client.setString(keyNamespace + ":current", "2|" + next, 60000);
            assertArrayEquals(body, request(port).body(), "Version-cache interval must remain effective");
            versioned.invalidateVersionCache();
            assertArrayEquals(changed, request(port).body(), "Invalidation must refresh native metadata");
            versioned = VersionedJsonCacheReader.create(client, namespace, 0);
            assertArrayEquals(changed, request(port).body());
            client.setString(keyNamespace + ":current", "1|" + current, 60000);
            assertArrayEquals(body, request(port).body(), "Zero interval must observe the next version");
            client.setString(keyNamespace + ":current", "3|1-expired", 60000);
            versioned = VersionedJsonCacheReader.create(client, namespace, 60000, new CacheFreshness(1, false));
            assertEquals(503, request(port).status());
            client.setBytes(keyNamespace + ":v:1-expired:id:7", body, 60000);
            versioned = VersionedJsonCacheReader.create(client, namespace, 60000, new CacheFreshness(1, true));
            var stale = request(port);
            assertEquals(200, stale.status());
            assertArrayEquals(body, stale.body());
            assertTrue(stale.headers().contains("x-cache-stale: true"));
            versioned = VersionedJsonCacheReader.create(client, namespace, 0);
            client.setString(keyNamespace + ":current", "4|missing", 60000);
            assertEquals(404, request(port).status());
            hashValue(redisHost, redisPort, keyNamespace + ":v:missing:id:7");
            assertUnavailable(request(port));
            client.setString(keyNamespace + ":current", "1|" + current, 60000);
            assertArrayEquals(body, request(port).body());
        } finally { versioned = null; snapshotId = 7; index = false; meta = false; }
    }

    private record Reply(int status, String headers, byte[] body) {}

    private static void assertUnavailable(Reply reply) {
        var expected = com.reactor.rust.http.ErrorResponses.from(
                new com.reactor.rust.exception.HttpErrorMapper.MappedError(
                        503, "cache_unavailable", "Cache is temporarily unavailable"));
        assertEquals(expected.getStatus().getCode(), reply.status());
        assertTrue(reply.headers().contains("application/problem+json"));
        assertArrayEquals(expected.getBody().getBody(), reply.body());
    }

    private static Reply request(int port) throws Exception {
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 3000);
            socket.setSoTimeout(10000);
            socket.getOutputStream().write(("GET /deferred HTTP/1.1\r\nHost: localhost\r\n"
                    + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            byte[] response = socket.getInputStream().readAllBytes();
            String wire = new String(response, StandardCharsets.ISO_8859_1);
            int end = wire.indexOf("\r\n\r\n");
            assertTrue(end > 0, wire);
            String headers = wire.substring(0, end).toLowerCase(java.util.Locale.ROOT);
            assertFalse(headers.contains("transfer-encoding: chunked"), "Fixture expects bounded, length-delimited bodies");
            return new Reply(Integer.parseInt(wire.substring(9, 12)), headers,
                    java.util.Arrays.copyOfRange(response, end + 4, response.length));
        } finally {
            if (pending != null) { pending.close(); pending = null; }
        }
    }

    private static void hashValue(String host, int port, String key) throws Exception {
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 3000);
            socket.setSoTimeout(3000);
            var out = socket.getOutputStream();
            out.write("*4\r\n".getBytes(StandardCharsets.US_ASCII));
            for (String part : List.of("HSET", key, "field", "value")) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                out.write(("$" + bytes.length + "\r\n").getBytes(StandardCharsets.US_ASCII));
                out.write(bytes); out.write('\r'); out.write('\n');
            }
            assertEquals(':', socket.getInputStream().read());
        }
    }

    public static final class Callbacks {
        public static int handleRustBodylessRequestIntoBuffer(int id, ByteBuffer out, int offset, int capacity,
                                                             String path, String query, String headers) {
            calls.incrementAndGet();
            var reader = versioned;
            var read = reader == null ? DeferredCacheRead.remote(cache, key, freshUntil, serveStale)
                    : index ? reader.bindIndex("segment").prepare("TR VIP")
                    : meta ? reader.prepareMeta() : reader.prepareById(snapshotId);
            var response = policy.reply(read);
            RawResponse raw = assertInstanceOf(RawResponse.class, response.getBody());
            pending = raw;
            assertEquals(0, raw.getBody().length, "Remote payload must not be materialized on the Java heap");
            assertTrue(capacity >= 18);
            out.position(offset);
            out.put("RJSTAT1!".getBytes(StandardCharsets.US_ASCII)).putShort((short) raw.nativeStatus(outerStatus))
                    .putInt(0).putInt(raw.getNativeId());
            return 18;
        }
    }
}
