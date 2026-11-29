package com.reactor.rust.cache.core;

import com.reactor.rust.cache.config.RustCacheConfig;
import com.reactor.rust.codegen.DirectJsonWriterProcessor;
import com.reactor.rust.json.DirectJsonWriter;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import java.net.URLClassLoader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "reactor.cache.redis.integration", matches = "true")
class DirectSnapshotWriteLiveTest {
    @TempDir static Path classes;
    private static URLClassLoader loader;
    private static Class<?> rowType;
    private static DirectJsonWriter<Object> generated;

    @BeforeAll
    @SuppressWarnings("unchecked")
    static void compileRealGeneratedWriter() throws Exception {
        var source = new SimpleJavaFileObject(URI.create("string:///directfixture/Row.java"),
                JavaFileObject.Kind.SOURCE) {
            @Override public CharSequence getCharContent(boolean ignoreErrors) {
                return """
                        package directfixture;
                        @com.reactor.rust.annotations.GenerateDirectJsonWriter
                        public record Row(long id, String name) {}
                        """;
            }
        };
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "A JDK is required to exercise the real writer processor");
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        try (var files = compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
            var task = compiler.getTask(null, files, diagnostics,
                    List.of("--release", "21", "-proc:full", "-classpath", System.getProperty("java.class.path"),
                            "-d", classes.toString(), "-s", classes.toString()), null, List.of(source));
            task.setProcessors(List.of(new DirectJsonWriterProcessor()));
            assertTrue(task.call(), diagnostics.getDiagnostics().toString());
        }
        loader = new URLClassLoader(new java.net.URL[]{classes.toUri().toURL()},
                DirectSnapshotWriteLiveTest.class.getClassLoader());
        rowType = loader.loadClass("directfixture.Row");
        generated = (DirectJsonWriter<Object>) loader.loadClass("directfixture.RowDirectJsonWriter")
                .getField("INSTANCE").get(null);
    }

    @AfterAll
    static void closeGeneratedLoader() throws Exception {
        if (loader != null) loader.close();
    }

    private static Object row(long id, String name) throws Exception {
        return rowType.getConstructor(long.class, String.class).newInstance(id, name);
    }

    private static RustCache cache() {
        var cache = RustCaches.create(RustCacheConfig.builder()
                .host(System.getProperty("reactor.cache.redis.integration.host", "127.0.0.1"))
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379))
                .snapshotBatchEnabled(true).build());
        assertTrue(cache.supportsOwnedSnapshotDirect(), "Rebuild the additive direct-append native library");
        return cache;
    }

    @Test
    void generatedWriterCopiesOnlyItsRangeAndPreservesKeysTtlCountsAndLegacyWrites() throws Exception {
        try (var cache = cache()) {
            String ns = "direct-" + UUID.randomUUID();
            var scratch = ByteBuffer.allocateDirect(512);
            scratch.put(0, (byte) 90).position(7).limit(400);
            Object value = row(-9, "\u00c7a\u011fr\u0131\n\"\\");
            String expected = "{\"id\":-9,\"name\":\"\u00c7a\u011fr\u0131\\n\\\"\\\\\"}";
            var calls = new AtomicInteger();
            DirectJsonWriter<Object> writer = (item, out, offset) -> {
                calls.incrementAndGet();
                return generated.write(item, out, offset);
            };
            cache.resetMetrics();
            var result = cache.versionedJsonWriter(ns).refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> {
                assertTrue(snapshot.supportsDirectWrites());
                snapshot.putByIdDirect(-9, value, writer, scratch);
                snapshot.putIndexDirect(" city ", "\u0130zmir", value, writer, scratch);
                snapshot.putMetaDirect(value, writer, scratch);
                snapshot.putById(2, "{}".getBytes(StandardCharsets.UTF_8));
                assertEquals(7, scratch.position());
                assertEquals(400, scratch.limit());
                assertEquals(90, scratch.get(0));
                for (int i = 7; i < 400; i++) scratch.put(i, (byte) 'x');
            });
            assertEquals(3, calls.get());
            assertTrue(result.published());
            assertEquals(5, result.writtenKeys());
            assertTrue(cache.metricsJson().contains("\"write_calls\":2"), cache.metricsJson());
            String prefix = ns + ":v:" + result.version();
            assertEquals(expected, cache.getString(prefix + ":id:-9"));
            assertEquals(expected, cache.getString(prefix + ":idx:city:%C4%B0zmir"));
            assertEquals(expected, cache.getString(prefix + ":meta"));
            assertEquals("{}", cache.getString(prefix + ":id:2"));
            assertEquals("1|" + result.version(), cache.getString(ns + ":current"));
            assertTrue(cache.ttlMillis(prefix + ":id:-9") > 0);
            assertTrue(cache.ttlMillis(ns + ":current") > 0);
            assertNull(cache.getString("lock:" + ns));
        }
    }

    @Test
    void generatedOverflowCallsProducerOnceAndCaughtFailureCannotPublishOrReplay() throws Exception {
        try (var cache = cache()) {
            String ns = "overflow-" + UUID.randomUUID();
            var writer = cache.versionedJsonWriter(ns, 2);
            var old = writer.refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> snapshot.putMeta("{}"));
            var calls = new AtomicInteger();
            var scratch = ByteBuffer.allocateDirect(64).position(3).limit(32);
            Object big = row(1, "x".repeat(500));
            DirectJsonWriter<Object> encode = (item, out, offset) -> {
                calls.incrementAndGet();
                return generated.write(item, out, offset);
            };
            assertThrows(RedisCacheException.class, () -> writer.refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> {
                snapshot.putById(10, new byte[]{'{', '}'});
                snapshot.putById(11, new byte[]{'{', '}'});
                assertEquals("{}", cache.getString(ns + ":v:" + snapshot.version() + ":id:10"));
                snapshot.putById(12, new byte[]{'{', '}'});
                assertEquals("{}", cache.getString(ns + ":v:" + snapshot.version() + ":id:10"));
                assertNull(cache.getString(ns + ":v:" + snapshot.version() + ":id:12"));
                assertThrows(RedisCacheException.class, () -> snapshot.putByIdDirect(1, big, encode, scratch));
                assertThrows(RedisCacheException.class, () -> snapshot.putByIdDirect(2, big, encode, scratch));
                assertNull(cache.getString(ns + ":v:" + snapshot.version() + ":id:12"));
                assertThrows(RedisCacheException.class, () -> snapshot.putMeta("{}"));
            }));
            assertEquals(1, calls.get());
            assertEquals(3, scratch.position());
            assertEquals(32, scratch.limit());
            assertEquals("1|" + old.version(), cache.getString(ns + ":current"));
            assertNull(cache.getString("lock:" + ns));
            assertTrue(writer.refreshSnapshotWithLock(ns, 30000, 60000,
                    snapshot -> snapshot.putMetaDirect(row(2, "ok"), generated, scratch)).published());
        }
    }

    @Test
    void caughtDirectWriterReentryOrClosePoisonsBeforeAppendWithoutReplay() {
        try (var cache = cache()) {
            for (int mode = 0; mode < 5; mode++) {
                String ns = "direct-reentry-" + UUID.randomUUID();
                var writer = cache.versionedJsonWriter(ns, 1);
                var old = writer.refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> snapshot.putMeta("{}"));
                var calls = new AtomicInteger();
                var scratch = ByteBuffer.allocateDirect(32).position(4).limit(24);
                int selected = mode;
                assertThrows(RedisCacheException.class, () -> writer.refreshSnapshotWithLock(
                        ns, 30000, 60000, snapshot -> {
                            DirectJsonWriter<Object> encode = (value, out, offset) -> {
                                calls.incrementAndGet();
                                assertThrows(RedisCacheException.class, () -> {
                                    switch (selected) {
                                        case 0 -> snapshot.putMeta("{}");
                                        case 1 -> snapshot.close();
                                        case 2 -> snapshot.supportsDirectWrites();
                                        case 3 -> snapshot.putMetaPlan(sink -> fail("Nested plan producer must not run"));
                                        default -> snapshot.putMetaDirect(null, (item, target, start) -> {
                                            fail("Nested direct writer must not run");
                                            return 2;
                                        }, scratch);
                                    }
                                });
                                out.put(offset, (byte) '{').put(offset + 1, (byte) '}');
                                out.position(5).limit(6);
                                return 2;
                            };
                            assertThrows(RedisCacheException.class,
                                    () -> snapshot.putByIdDirect(1, null, encode, scratch));
                            // A failed producer must never publish its pending tail.
                            assertNull(cache.getString(ns + ":v:" + snapshot.version() + ":id:1"));
                            assertThrows(RedisCacheException.class, () -> snapshot.putMeta("{}"));
                        }));
                assertEquals(1, calls.get());
                assertEquals(4, scratch.position());
                assertEquals(24, scratch.limit());
                assertEquals("1|" + old.version(), cache.getString(ns + ":current"));
                assertEquals("{}", cache.getString(ns + ":v:" + old.version() + ":meta"));
                assertNull(cache.getString("lock:" + ns));
            }
        }
    }

    @Test
    void directRowsFlushBeforeCrossingTheExistingBatchByteBound() throws Exception {
        try (var cache = cache()) {
            String ns = "direct-flush-" + UUID.randomUUID();
            var scratch = ByteBuffer.allocateDirect(700000);
            Object value = row(1, "x".repeat(600000));
            var calls = new AtomicInteger();
            DirectJsonWriter<Object> encode = (item, out, offset) -> {
                calls.incrementAndGet();
                return generated.write(item, out, offset);
            };
            var result = cache.versionedJsonWriter(ns, 256).refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> {
                snapshot.putByIdDirect(1, value, encode, scratch);
                snapshot.putByIdDirect(2, value, encode, scratch);
                String prefix = ns + ":v:" + snapshot.version();
                assertNotNull(cache.getBytes(prefix + ":id:1"));
                assertNull(cache.getBytes(prefix + ":id:2"));
                assertNull(cache.getString(ns + ":current"));
            });
            assertEquals(2, calls.get());
            assertEquals(3, result.writtenKeys());
            assertArrayEquals(cache.getBytes(ns + ":v:" + result.version() + ":id:1"),
                    cache.getBytes(ns + ":v:" + result.version() + ":id:2"));
        }
    }

    @Test
    void exceptionsErrorsAndInvalidLengthsPoisonWithoutInvokingProducerAgain() {
        try (var cache = cache()) {
            for (int failure = 0; failure < 5; failure++) {
                String ns = "callback-" + UUID.randomUUID();
                int mode = failure;
                var calls = new AtomicInteger();
                var scratch = ByteBuffer.allocateDirect(32).position(4).limit(24);
                DirectJsonWriter<Object> broken = (value, out, offset) -> {
                    calls.incrementAndGet();
                    out.position(5).limit(6);
                    return switch (mode) {
                        case 0 -> throw new IllegalArgumentException("producer");
                        case 1 -> throw new AssertionError("producer");
                        case 2 -> 0;
                        case 3 -> 21;
                        default -> Integer.MIN_VALUE;
                    };
                };
                Class<? extends Throwable> expectedFailure = mode == 1 ? AssertionError.class : RuntimeException.class;
                assertThrows(RedisCacheException.class, () -> cache.versionedJsonWriter(ns)
                        .refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> {
                            assertThrows(expectedFailure,
                                    () -> snapshot.putMetaDirect(null, broken, scratch));
                            assertThrows(RedisCacheException.class,
                                    () -> snapshot.putMetaDirect(null, broken, scratch));
                        }));
                assertEquals(1, calls.get());
                assertEquals(4, scratch.position());
                assertEquals(24, scratch.limit());
                assertNull(cache.getString(ns + ":current"));
            }
        }
    }

    @Test
    void invalidScratchIsRejectedBeforeProducerWithoutHeapFallback() {
        try (var cache = cache()) {
            for (var scratch : List.of(ByteBuffer.allocate(32), ByteBuffer.allocateDirect(32).asReadOnlyBuffer(),
                    ByteBuffer.allocateDirect(1).limit(0), ByteBuffer.allocateDirect(1048577))) {
                String ns = "scratch-" + UUID.randomUUID();
                var calls = new AtomicInteger();
                assertThrows(RedisCacheException.class, () -> cache.versionedJsonWriter(ns)
                        .refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> {
                            assertThrows(IllegalArgumentException.class, () -> snapshot.putMetaDirect(null,
                                    (value, out, offset) -> { calls.incrementAndGet(); return 2; }, scratch));
                        }));
                assertEquals(0, calls.get());
                assertNull(cache.getString(ns + ":current"));
            }
        }
    }

    @Test
    void entryBoundIncludesKeyAndFramingAndNativeFailureIsTerminal() throws Exception {
        try (var cache = cache()) {
            String ns = "entry-bound-" + UUID.randomUUID();
            var scratch = ByteBuffer.allocateDirect(1048576);
            int overhead = "{\"id\":1,\"name\":\"\"}".getBytes(StandardCharsets.UTF_8).length;
            Object value = row(1, "a".repeat(scratch.capacity() - overhead));
            var calls = new AtomicInteger();
            assertThrows(RedisCacheException.class, () -> cache.versionedJsonWriter(ns)
                    .refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> {
                        assertThrows(RedisCacheException.class, () -> snapshot.putByIdDirect(1, value,
                                (item, out, offset) -> {
                                    calls.incrementAndGet();
                                    int length = generated.write(item, out, offset);
                                    assertEquals(scratch.capacity(), length);
                                    return length;
                                }, scratch));
                        assertThrows(RedisCacheException.class, () -> snapshot.putMeta("{}"));
                    }));
            assertEquals(1, calls.get());
            assertNull(cache.getString(ns + ":current"));
        }
    }

    @Test
    void nativeBoundaryRejectsInvalidRangesAndCannotReplayOrCommitItsTail() {
        try (var cache = cache()) {
            var direct = ByteBuffer.allocateDirect(32);
            Object[][] cases = {
                    {direct, -1, 1}, {direct, 0, 0}, {direct, 0, -1}, {direct, 33, 1}, {direct, 4, 29},
                    {direct, Integer.MAX_VALUE, Integer.MAX_VALUE}, {ByteBuffer.allocate(32), 0, 2},
                    {null, 0, 2}, {ByteBuffer.allocateDirect(1048577), 0, 1048577}
            };
            for (Object[] invalid : cases) {
                String ns = "native-bound-" + UUID.randomUUID();
                long batch = cache.createOwnedSnapshot(ns, "1", 60000, 256);
                assertNotEquals(0, batch);
                try {
                    cache.putOwnedSnapshot(batch, 2, 0, null, null, new byte[]{'{', '}'});
                    cache.resetMetrics();
                    assertThrows(RedisCacheException.class, () -> cache.putOwnedSnapshotDirect(batch, 0, 1,
                            null, null, (ByteBuffer) invalid[0], (int) invalid[1], (int) invalid[2]));
                    assertThrows(RedisCacheException.class, () -> cache.putOwnedSnapshot(batch, 2, 0,
                            null, null, new byte[]{'{', '}'}));
                    assertThrows(RedisCacheException.class,
                            () -> cache.commitOwnedSnapshot(batch, "lock:" + ns, "owner", 1));
                    assertTrue(cache.metricsJson().contains("\"write_calls\":0"), cache.metricsJson());
                    assertNull(cache.getString(ns + ":v:1:meta"));
                    assertNull(cache.getString(ns + ":current"));
                } finally {
                    cache.closeOwnedSnapshot(batch);
                }
            }
        }
    }

    @Test
    void lostFlushReplyDoesNotReplayTheWriteOrAllowTailCommit() throws Exception {
        try (var server = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(5000);
            var received = new CompletableFuture<String>();
            var peer = new Thread(() -> {
                try (var socket = server.accept()) {
                    socket.setSoTimeout(5000);
                    var input = socket.getInputStream();
                    int count = Integer.parseInt(respLine(input).substring(1));
                    String command = null;
                    for (int i = 0; i < count; i++) {
                        int length = Integer.parseInt(respLine(input).substring(1));
                        byte[] bytes = input.readNBytes(length);
                        if (bytes.length != length || input.read() != '\r' || input.read() != '\n') {
                            throw new java.io.IOException("Incomplete command");
                        }
                        if (i == 0) command = new String(bytes, StandardCharsets.US_ASCII);
                    }
                    received.complete(command);
                    // The write may have been applied; disconnect without acknowledging it.
                } catch (Throwable failure) {
                    received.completeExceptionally(failure);
                }
            }, "direct-snapshot-lost-reply");
            peer.setDaemon(true);
            peer.start();
            try (var cache = RustCaches.create(RustCacheConfig.builder().host(server.getInetAddress().getHostAddress())
                    .port(server.getLocalPort()).readTimeoutMs(1000).writeTimeoutMs(1000)
                    .snapshotBatchEnabled(true).build())) {
                assertTrue(cache.supportsOwnedSnapshotDirect());
                long batch = cache.createOwnedSnapshot("lost-reply", "1", 60000, 1);
                try {
                    var scratch = ByteBuffer.allocateDirect(16).put((byte) '{').put((byte) '}');
                    cache.resetMetrics();
                    assertThrows(RedisCacheException.class, () -> cache.putOwnedSnapshotDirect(
                            batch, 2, 0, null, null, scratch, 0, 2));
                    assertEquals("SET", received.get(5, TimeUnit.SECONDS));
                    assertThrows(RedisCacheException.class, () -> cache.putOwnedSnapshotDirect(
                            batch, 2, 0, null, null, scratch, 0, 2));
                    assertThrows(RedisCacheException.class,
                            () -> cache.commitOwnedSnapshot(batch, "lock:lost-reply", "owner", 1));
                    assertTrue(cache.metricsJson().contains("\"write_calls\":1"), cache.metricsJson());
                    server.setSoTimeout(200);
                    assertThrows(SocketTimeoutException.class, server::accept);
                } finally {
                    cache.closeOwnedSnapshot(batch);
                }
            } finally {
                server.close();
                peer.join(5000);
                assertFalse(peer.isAlive());
            }
        }
    }

    private static String respLine(InputStream input) throws java.io.IOException {
        var bytes = new ByteArrayOutputStream();
        for (int value; (value = input.read()) >= 0;) {
            if (value == '\r') {
                if (input.read() != '\n') throw new java.io.IOException("Invalid RESP line");
                return bytes.toString(StandardCharsets.US_ASCII);
            }
            if (bytes.size() >= 128) throw new java.io.IOException("Oversized RESP line");
            bytes.write(value);
        }
        throw new java.io.EOFException("Missing RESP line");
    }
}
