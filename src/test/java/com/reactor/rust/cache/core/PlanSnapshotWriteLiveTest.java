package com.reactor.rust.cache.core;

import com.reactor.rust.cache.config.RustCacheConfig;
import com.reactor.rust.cache.versioned.VersionedJsonSnapshot;
import com.reactor.rust.json.NativeJsonPlan;
import com.reactor.rust.bridge.NativeBridge;
import com.reactor.rust.cache.internal.nativebridge.NativeRedisBridge;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.reactor.rust.json.NativeJsonPlan.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "reactor.cache.redis.integration", matches = "true")
class PlanSnapshotWriteLiveTest {
    @Test
    void runtimeKeepsPublishedAbiAndUsesIndependentPlanCapabilityOne() throws Exception {
        assertEquals(29, NativeBridge.nativeAbiVersion());
        var redisAbi = NativeRedisBridge.class.getDeclaredMethod("nativeAbiVersion");
        var planCapability = NativeRedisBridge.class.getDeclaredMethod("nativeOwnedSnapshotPlanVersion");
        redisAbi.setAccessible(true);
        planCapability.setAccessible(true);
        assertEquals(6, redisAbi.invoke(null));
        assertEquals(1, planCapability.invoke(null));
        assertTrue(NativeRedisBridge.supportsOwnedSnapshotPlan());
    }

    private static RustCache cache() {
        var cache = RustCaches.create(RustCacheConfig.builder()
                .host(System.getProperty("reactor.cache.redis.integration.host", "127.0.0.1"))
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379))
                .snapshotBatchEnabled(true).build());
        assertTrue(cache.supportsOwnedSnapshotPlan(), "Matching additive JSON-plan append native library required");
        return cache;
    }

    private static NativeJsonPlan plan() {
        return NativeJsonPlan.register(new NativeJsonPlan.Field("id", LONG), new NativeJsonPlan.Field("name", STRING));
    }

    private static void append(VersionedJsonSnapshot.PlanPacketConsumer sink, NativeJsonPlan plan, long id, String name) {
        plan.withPacket(values -> values.putLong(id).putString(name), sink);
    }

    @Test
    void fusedByIdIndexAndMetaPreserveJsonKeysTtlFencingAndLegacyMix() {
        try (var cache = cache()) {
            var plan = plan();
            String ns = "plan-" + UUID.randomUUID();
            var calls = new AtomicInteger();
            var result = cache.versionedJsonWriter(ns).refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> {
                assertTrue(snapshot.supportsPlanWrites());
                snapshot.putByIdPlan(Long.MIN_VALUE, sink -> {
                    calls.incrementAndGet();
                    append(sink, plan, Long.MIN_VALUE, "\u0130pek\ud83d\ude80\n\"\\");
                });
                snapshot.putIndexPlan(" city ", "\u0130zmir", sink -> append(sink, plan, 1, null));
                snapshot.putMetaPlan(sink -> append(sink, plan, Long.MAX_VALUE, ""));
                snapshot.putMeta("{\"legacy\":true}");
            });
            assertTrue(result.published());
            assertEquals(5, result.writtenKeys());
            String prefix = ns + ":v:" + result.version();
            assertEquals("{\"id\":-9223372036854775808,\"name\":\"\u0130pek\ud83d\ude80\\n\\\"\\\\\"}",
                    cache.getString(prefix + ":id:" + Long.MIN_VALUE));
            assertEquals("{\"id\":1,\"name\":null}", cache.getString(prefix + ":idx:city:%C4%B0zmir"));
            assertEquals("{\"legacy\":true}", cache.getString(prefix + ":meta"));
            assertEquals("1|" + result.version(), cache.getString(ns + ":current"));
            assertTrue(cache.ttlMillis(prefix + ":id:" + Long.MIN_VALUE) > 0);
            assertTrue(cache.ttlMillis(ns + ":current") > 0);
            assertNull(cache.getString("lock:" + ns));
            assertEquals(1, calls.get());
            assertEquals(0, NativeJsonPlan.inFlightPackets());
        }
    }

    @Test
    void producerFailuresMissingDuplicateAppendAndCaughtReentryCannotPublish() {
        try (var cache = cache()) {
            var plan = plan();
            for (int mode = 0; mode < 8; mode++) {
                String ns = "plan-callback-" + UUID.randomUUID();
                int selected = mode;
                var calls = new AtomicInteger();
                assertThrows(RedisCacheException.class, () -> cache.versionedJsonWriter(ns)
                        .refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> {
                            Class<? extends Throwable> expected = selected == 1 ? AssertionError.class : RuntimeException.class;
                            assertThrows(expected,
                                    () -> snapshot.putMetaPlan(sink -> {
                                        calls.incrementAndGet();
                                        switch (selected) {
                                            case 0 -> throw new IllegalArgumentException("producer");
                                            case 1 -> throw new AssertionError("producer");
                                            case 2 -> { }
                                            case 3 -> {
                                                append(sink, plan, 1, "first");
                                                assertThrows(RedisCacheException.class, () -> append(sink, plan, 2, "duplicate"));
                                            }
                                            case 4 -> {
                                                assertThrows(RedisCacheException.class, () -> snapshot.putMeta("{}"));
                                                assertThrows(RedisCacheException.class, () -> append(sink, plan, 1, "after reentry"));
                                            }
                                            case 5 -> {
                                                assertThrows(RedisCacheException.class, snapshot::close);
                                                assertThrows(RedisCacheException.class, () -> append(sink, plan, 1, "after close"));
                                            }
                                            case 6 -> assertThrows(IllegalArgumentException.class,
                                                    () -> sink.accept(1, ByteBuffer.allocate(8), 8));
                                            default -> throw new java.util.concurrent.CancellationException("producer cancelled");
                                        }
                                    }));
                            assertThrows(RedisCacheException.class, () -> snapshot.putMeta("{}"));
                        }));
                assertEquals(1, calls.get());
                assertNull(cache.getString(ns + ":current"));
                assertNull(cache.getString("lock:" + ns));
                assertEquals(0, NativeJsonPlan.inFlightPackets());
            }
        }
    }

    @Test
    void caughtPostAppendProducerFailurePoisonsPublicationWithoutPacketReplay() {
        try (var cache = cache()) {
            var plan = plan();
            for (int mode = 0; mode < 3; mode++) {
                String ns = "plan-post-append-" + UUID.randomUUID();
                var writer = cache.versionedJsonWriter(ns, 1);
                var old = writer.refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> snapshot.putMeta("{}"));
                int selected = mode;
                var calls = new AtomicInteger();
                assertThrows(RedisCacheException.class, () -> writer.refreshSnapshotWithLock(
                        ns, 30000, 60000, snapshot -> {
                            Class<? extends Throwable> expected = selected == 2
                                    ? AssertionError.class : RuntimeException.class;
                            assertThrows(expected, () -> snapshot.putMetaPlan(sink -> {
                                calls.incrementAndGet();
                                append(sink, plan, 1, "flushed once");
                                assertEquals(0, NativeJsonPlan.inFlightPackets());
                                assertEquals("{\"id\":1,\"name\":\"flushed once\"}",
                                        cache.getString(ns + ":v:" + snapshot.version() + ":meta"));
                                if (selected == 0) throw new IllegalArgumentException("after append");
                                if (selected == 1) throw new java.util.concurrent.CancellationException("after append");
                                throw new AssertionError("after append");
                            }));
                            assertThrows(RedisCacheException.class, () -> snapshot.putMeta("{}"));
                        }));
                assertEquals(1, calls.get());
                assertEquals("1|" + old.version(), cache.getString(ns + ":current"));
                assertEquals("{}", cache.getString(ns + ":v:" + old.version() + ":meta"));
                assertNull(cache.getString("lock:" + ns));
                assertEquals(0, NativeJsonPlan.inFlightPackets());
            }
        }
    }

    @Test
    void escapedOutputFlushesBeforeExistingOneMiBBatchBoundWithoutPacketReplay() {
        try (var cache = cache()) {
            var plan = plan();
            String ns = "plan-bytes-" + UUID.randomUUID();
            String text = "\u0000".repeat(8000);
            var calls = new AtomicInteger();
            var result = cache.versionedJsonWriter(ns, 256).refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> {
                for (int i = 0; i < 40; i++) {
                    long id = i;
                    snapshot.putByIdPlan(id, sink -> {
                        calls.incrementAndGet();
                        append(sink, plan, id, text);
                    });
                }
                assertNotNull(cache.getString(ns + ":v:" + snapshot.version() + ":id:0"));
                assertNull(cache.getString(ns + ":v:" + snapshot.version() + ":id:39"));
                assertNull(cache.getString(ns + ":current"));
            });
            assertEquals(41, result.writtenKeys());
            assertEquals(40, calls.get());
            assertEquals("{\"id\":39,\"name\":\"" + "\\u0000".repeat(8000) + "\"}",
                    cache.getString(ns + ":v:" + result.version() + ":id:39"));
            assertEquals(0, NativeJsonPlan.inFlightPackets());
        }
    }

    @Test
    void nativeMalformedPacketPoisonsOwnedBatchAndCannotCommitItsTail() {
        try (var cache = cache()) {
            var plan = plan();
            int[] planId = new int[1];
            try (var packed = plan.pack(values -> values.putLong(1).putString("ok"))) {
                packed.consumePacket((id, packet, length) -> planId[0] = id);
            }
            for (int mode = 0; mode < 5; mode++) {
                String ns = "plan-invalid-" + UUID.randomUUID();
                long batch = cache.createOwnedSnapshot(ns, "1", 60000, 256);
                assertNotEquals(0, batch);
                try {
                    cache.putOwnedSnapshot(batch, 2, 0, null, null, new byte[]{'{', '}'});
                    int selected = mode;
                    var invalid = ByteBuffer.allocateDirect(16).order(ByteOrder.LITTLE_ENDIAN);
                    invalid.put(0, (byte) 1).put(1, (byte) 2);
                    assertThrows(RedisCacheException.class, () -> cache.putOwnedSnapshotPlan(batch, 2, 0, null, null,
                            selected == 0 ? Integer.MAX_VALUE : planId[0],
                            selected == 1 ? ByteBuffer.allocate(16) : selected == 2 ? null : invalid,
                            selected == 3 ? 16385 : 2));
                    assertThrows(RedisCacheException.class, () -> cache.putOwnedSnapshot(batch, 2, 0,
                            null, null, new byte[]{'{', '}'}));
                    assertThrows(RedisCacheException.class, () -> cache.commitOwnedSnapshot(batch, "lock:" + ns, "owner", 1));
                    assertNull(cache.getString(ns + ":v:1:meta"));
                    assertNull(cache.getString(ns + ":current"));
                } finally {
                    cache.closeOwnedSnapshot(batch);
                }
            }
        }
    }

    @Test
    void caughtLegacyValidationErrorsCannotPublishFusedTailOrReplacePreviousPointer() {
        try (var cache = cache()) {
            var plan = plan();
            for (int mode = 0; mode < 7; mode++) {
                String ns = "plan-legacy-" + UUID.randomUUID();
                var writer = cache.versionedJsonWriter(ns);
                var old = writer.refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> snapshot.putMeta("{}"));
                int selected = mode;
                assertThrows(RedisCacheException.class, () -> writer.refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> {
                    snapshot.putMetaPlan(sink -> append(sink, plan, 1, "unpublished"));
                    assertThrows(RuntimeException.class, () -> {
                        switch (selected) {
                            case 0 -> snapshot.putById(2, null);
                            case 1 -> snapshot.putIndex("name", "value", null);
                            case 2 -> snapshot.putMeta((byte[]) null);
                            case 3 -> snapshot.putMeta((String) null);
                            case 4 -> snapshot.putIndex(" ", "value", new byte[]{'{', '}'});
                            case 5 -> snapshot.putIndex("name", null, new byte[]{'{', '}'});
                            default -> snapshot.putIndex("x".repeat(257), "value", new byte[]{'{', '}'});
                        }
                    });
                    assertThrows(RedisCacheException.class, () -> snapshot.putMeta("{}"));
                }));
                assertEquals("1|" + old.version(), cache.getString(ns + ":current"));
                assertNull(cache.getString("lock:" + ns));
                assertEquals(0, NativeJsonPlan.inFlightPackets());
            }
        }
    }

    @Test
    void nativeLegacyValidationPoisonsExistingBatchEvenWhenCallerCatchesIt() throws Exception {
        try (var cache = cache()) {
            var clientField = RustCache.class.getDeclaredField("clientId");
            clientField.setAccessible(true);
            int clientId = clientField.getInt(cache);
            for (int mode = 0; mode < 4; mode++) {
                String ns = "plan-native-legacy-" + UUID.randomUUID();
                long batch = cache.createOwnedSnapshot(ns, "1", 60000, 256);
                try {
                    cache.putOwnedSnapshot(batch, 2, 0, null, null, new byte[]{'{', '}'});
                    int selected = mode;
                    assertThrows(RedisCacheException.class, () -> NativeRedisBridge.putOwnedSnapshot(
                            clientId, batch, selected == 0 ? 3 : selected == 3 ? 2 : 1, 0,
                            selected == 1 ? null : "name", selected == 2 ? null : "value",
                            selected == 3 ? null : new byte[]{'{', '}'}));
                    assertThrows(RedisCacheException.class, () -> cache.putOwnedSnapshot(batch, 2, 0,
                            null, null, new byte[]{'{', '}'}));
                    assertThrows(RedisCacheException.class, () -> cache.commitOwnedSnapshot(batch, "lock:" + ns, "owner", 1));
                    assertNull(cache.getString(ns + ":v:1:meta"));
                    assertNull(cache.getString(ns + ":current"));
                } finally {
                    cache.closeOwnedSnapshot(batch);
                }
            }
        }
    }

    @Test
    void lostLeaseAndInterruptedProducerPreservePreviousPointerAndReleasePacket() {
        try (var cache = cache()) {
            var plan = plan();
            for (boolean interrupt : new boolean[]{false, true}) {
                String ns = "plan-fence-" + UUID.randomUUID();
                var writer = cache.versionedJsonWriter(ns);
                var old = writer.refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> snapshot.putMeta("{}"));
                try {
                    assertThrows(RedisCacheException.class, () -> writer.refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> {
                        snapshot.putMetaPlan(sink -> append(sink, plan, 2, "unpublished"));
                        if (interrupt) Thread.currentThread().interrupt();
                        else cache.delete("lock:" + ns);
                    }));
                    if (interrupt) assertTrue(Thread.currentThread().isInterrupted());
                } finally {
                    Thread.interrupted();
                }
                assertEquals("1|" + old.version(), cache.getString(ns + ":current"));
                assertEquals(0, NativeJsonPlan.inFlightPackets());
            }
        }
    }

    @Test
    void escapedConsumerIsInvalidAfterProducerReturn() {
        try (var cache = cache()) {
            var plan = plan();
            String ns = "plan-scope-" + UUID.randomUUID();
            var escaped = new AtomicReference<VersionedJsonSnapshot.PlanPacketConsumer>();
            var result = cache.versionedJsonWriter(ns).refreshSnapshotWithLock(ns, 30000, 60000, snapshot ->
                    snapshot.putMetaPlan(sink -> { escaped.set(sink); append(sink, plan, 1, "ok"); }));
            assertTrue(result.published());
            assertThrows(RedisCacheException.class, () -> append(escaped.get(), plan, 2, "late"));
            assertEquals("{\"id\":1,\"name\":\"ok\"}", cache.getString(ns + ":v:" + result.version() + ":meta"));
            assertEquals(0, NativeJsonPlan.inFlightPackets());
        }
    }

    @Test
    void caughtCrossThreadConsumerMisuseStillPreventsPublication() {
        try (var cache = cache()) {
            var plan = plan();
            String ns = "plan-thread-" + UUID.randomUUID();
            assertThrows(RedisCacheException.class, () -> cache.versionedJsonWriter(ns)
                    .refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> snapshot.putMetaPlan(sink -> {
                        var failure = new AtomicReference<Throwable>();
                        var wrongThread = new Thread(() -> {
                            try { append(sink, plan, 1, "wrong thread"); }
                            catch (Throwable rejected) { failure.set(rejected); }
                        }, "plan-consumer-scope-test");
                        wrongThread.start();
                        try { wrongThread.join(2000); }
                        catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError(interrupted);
                        }
                        assertFalse(wrongThread.isAlive());
                        assertInstanceOf(RedisCacheException.class, failure.get());
                        append(sink, plan, 2, "cannot rescue failed scope");
                    })));
            assertNull(cache.getString(ns + ":current"));
            assertEquals(0, NativeJsonPlan.inFlightPackets());
        }
    }

    @Test
    void fusedFlushWithLostReplyIsNotReplayedAndCannotPublishTail() throws Exception {
        var plan = plan();
        try (var server = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(5000);
            var received = new java.util.concurrent.CompletableFuture<String>();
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
                            throw new java.io.IOException("Incomplete RESP command");
                        }
                        if (i == 0) command = new String(bytes, java.nio.charset.StandardCharsets.US_ASCII);
                    }
                    received.complete(command);
                    // The write may have applied. Disconnect without acknowledging it.
                } catch (Throwable failure) {
                    received.completeExceptionally(failure);
                }
            }, "plan-snapshot-lost-reply");
            peer.setDaemon(true);
            peer.start();
            try (var cache = RustCaches.create(RustCacheConfig.builder().host(server.getInetAddress().getHostAddress())
                    .port(server.getLocalPort()).readTimeoutMs(1000).writeTimeoutMs(1000)
                    .snapshotBatchEnabled(true).build())) {
                assertTrue(cache.supportsOwnedSnapshotPlan());
                long batch = cache.createOwnedSnapshot("plan-lost-reply", "1", 60000, 1);
                assertNotEquals(0, batch);
                try {
                    cache.resetMetrics();
                    try (var packed = plan.pack(values -> values.putLong(1).putString("once"))) {
                        assertThrows(RedisCacheException.class, () -> packed.consumePacket((id, packet, length) ->
                                cache.putOwnedSnapshotPlan(batch, 2, 0, null, null, id, packet, length)));
                    }
                    assertEquals("SET", received.get(5, java.util.concurrent.TimeUnit.SECONDS));
                    assertThrows(RedisCacheException.class, () -> cache.putOwnedSnapshot(batch, 2, 0,
                            null, null, new byte[]{'{', '}'}));
                    assertThrows(RedisCacheException.class,
                            () -> cache.commitOwnedSnapshot(batch, "lock:plan-lost-reply", "owner", 1));
                    assertTrue(cache.metricsJson().contains("\"write_calls\":1"), cache.metricsJson());
                    server.setSoTimeout(200);
                    assertThrows(java.net.SocketTimeoutException.class, server::accept);
                    assertEquals(0, NativeJsonPlan.inFlightPackets());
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

    @Test
    void fullBatchesFlushOnceBeforeAtomicPointerPublication() {
        try (var cache = cache()) {
            var plan = plan();
            for (int rows : new int[]{0, 1, 2, 3, 4, 5}) {
                String ns = "plan-tail-" + UUID.randomUUID();
                cache.resetMetrics();
                var result = cache.versionedJsonWriter(ns, 2).refreshSnapshotWithLock(
                        ns, 30000, 60000, snapshot -> {
                            for (int i = 0; i < rows; i++) {
                                int id = i;
                                snapshot.putByIdPlan(id, sink -> append(sink, plan, id, "tail"));
                                String value = cache.getString(ns + ":v:" + snapshot.version() + ":id:" + id);
                                if ((id + 1) % 2 == 0) {
                                    assertEquals("{\"id\":" + id + ",\"name\":\"tail\"}", value);
                                } else {
                                    assertNull(value);
                                }
                                assertNull(cache.getString(ns + ":current"));
                            }
                            assertNull(cache.getString(ns + ":current"));
                        });
                assertTrue(result.published());
                assertEquals(rows + 1, result.writtenKeys());
                // Acquire, full-batch pipelines and one fenced pointer/tail publication.
                int writes = 2 + rows / 2;
                assertTrue(cache.metricsJson().matches("(?s).*\"write_calls\":" + writes + "[,}].*"), cache.metricsJson());
                assertEquals("1|" + result.version(), cache.getString(ns + ":current"));
                for (int id = 0; id < rows; id++) {
                    String key = ns + ":v:" + result.version() + ":id:" + id;
                    assertEquals("{\"id\":" + id + ",\"name\":\"tail\"}", cache.getString(key));
                    assertTrue(cache.ttlMillis(key) > 0);
                }
                assertNull(cache.getString("lock:" + ns));
            }
        }
    }

    @Test
    void sixtyFourRowBatchesPreserveFlushBoundariesAndFencedPublication() {
        try (var cache = cache()) {
            var plan = plan();
            for (int rows : new int[]{63, 64, 65, 128, 129}) {
                String ns = "plan-full-tail-" + UUID.randomUUID();
                cache.resetMetrics();
                var result = cache.versionedJsonWriter(ns, 64).refreshSnapshotWithLock(
                        ns, 30000, 60000, snapshot -> {
                            for (int id = 0; id < rows; id++) {
                                int value = id;
                                snapshot.putByIdPlan(id, sink -> append(sink, plan, value, "tail"));
                            }
                            assertNull(cache.getString(ns + ":current"));
                            String last = cache.getString(ns + ":v:" + snapshot.version() + ":id:" + (rows - 1));
                            if (rows % 64 == 0) {
                                assertEquals("{\"id\":" + (rows - 1) + ",\"name\":\"tail\"}", last);
                            } else {
                                assertNull(last);
                            }
                            if (rows > 64) {
                                assertEquals("{\"id\":0,\"name\":\"tail\"}",
                                        cache.getString(ns + ":v:" + snapshot.version() + ":id:0"));
                            }
                        });
                assertTrue(result.published());
                assertEquals(rows + 1, result.writtenKeys());
                int expectedWrites = 2 + rows / 64;
                assertTrue(cache.metricsJson().matches("(?s).*\"write_calls\":" + expectedWrites + "[,}].*"),
                        cache.metricsJson());
                assertEquals("1|" + result.version(), cache.getString(ns + ":current"));
                for (int id = 0; id < rows; id++) {
                    assertEquals("{\"id\":" + id + ",\"name\":\"tail\"}",
                            cache.getString(ns + ":v:" + result.version() + ":id:" + id));
                }
                assertNull(cache.getString("lock:" + ns));
                assertEquals(0, NativeJsonPlan.inFlightPackets());
            }
        }
    }

    @Test
    void producerFailureAfterFullBatchNeverPublishesPointer() {
        try (var cache = cache()) {
            var plan = plan();
            String ns = "plan-discard-tail-" + UUID.randomUUID();
            var version = new AtomicReference<String>();
            assertThrows(RedisCacheException.class, () -> cache.versionedJsonWriter(ns, 1)
                    .refreshSnapshotWithLock(ns, 30000, 60000, snapshot -> {
                        version.set(snapshot.version());
                        snapshot.putByIdPlan(0, sink -> append(sink, plan, 0, "already flushed"));
                        snapshot.putByIdPlan(1, sink -> append(sink, plan, 1, "discard"));
                        throw new IllegalStateException("DB failed after final row");
                    }));
            assertNull(cache.getString(ns + ":current"));
            String unpublishedKey = ns + ":v:" + version.get() + ":id:1";
            assertEquals("{\"id\":1,\"name\":\"discard\"}", cache.getString(unpublishedKey));
            assertTrue(cache.ttlMillis(unpublishedKey) > 0);
            String flushedKey = ns + ":v:" + version.get() + ":id:0";
            assertEquals("{\"id\":0,\"name\":\"already flushed\"}", cache.getString(flushedKey));
            assertTrue(cache.ttlMillis(flushedKey) > 0);
            assertNull(cache.getString("lock:" + ns));
            assertEquals(0, NativeJsonPlan.inFlightPackets());
        }
    }

    private static String respLine(java.io.InputStream input) throws java.io.IOException {
        var line = new java.io.ByteArrayOutputStream();
        int ch;
        while ((ch = input.read()) != -1) {
            if (ch == '\r') {
                if (input.read() != '\n') throw new java.io.IOException("Invalid RESP line");
                return line.toString(java.nio.charset.StandardCharsets.US_ASCII);
            }
            line.write(ch);
        }
        throw new java.io.EOFException("Incomplete RESP line");
    }
}
