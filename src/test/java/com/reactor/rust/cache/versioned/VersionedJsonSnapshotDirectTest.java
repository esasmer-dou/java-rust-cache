package com.reactor.rust.cache.versioned;

import com.reactor.rust.cache.core.RedisCacheException;
import com.reactor.rust.json.DirectJsonWriter;
import com.reactor.rust.json.NativeJsonPlan;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class VersionedJsonSnapshotDirectTest {
    @Test
    void planConsumerIsThePacketConsumerAndForwardsArgumentsWithoutAnAdapter() {
        var packet = ByteBuffer.allocateDirect(8).asReadOnlyBuffer();
        var calls = new AtomicInteger();
        VersionedJsonSnapshot.PlanPacketConsumer consumer = (id, view, length) -> {
            assertEquals(17, id);
            assertSame(packet, view);
            assertEquals(5, length);
            calls.incrementAndGet();
        };
        NativeJsonPlan.PacketConsumer bridge = consumer;
        assertSame(consumer, bridge);
        bridge.accept(17, packet, 5);
        assertEquals(1, calls.get());
    }

    @Test
    void planConsumerBridgePreservesFailureIdentityWithoutRetry() {
        for (Throwable failure : new Throwable[]{new IllegalArgumentException("sink"), new AssertionError("sink"),
                new java.util.concurrent.CancellationException("sink")}) {
            var calls = new AtomicInteger();
            VersionedJsonSnapshot.PlanPacketConsumer consumer = (id, packet, length) -> {
                calls.incrementAndGet();
                if (failure instanceof RuntimeException runtime) throw runtime;
                throw (Error) failure;
            };
            assertSame(failure, assertThrows(failure.getClass(), () -> consumer.accept(17, null, 0)));
            assertEquals(1, calls.get());
        }
    }

    @Test
    void caughtLegacyValidationErrorsPoisonHeapSnapshotBeforePublish() {
        for (int mode = 0; mode < 7; mode++) {
            try (var snapshot = new VersionedJsonSnapshot(null, "legacy", "1", 1, 60000, 4)) {
                snapshot.putById(1, new byte[]{'{', '}'});
                int selected = mode;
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
                assertThrows(RedisCacheException.class, snapshot::publish);
            }
        }
    }

    @Test
    void interruptedPublicationPoisonsSnapshotWithoutClearingInterruptOrFlushing() {
        try (var snapshot = new VersionedJsonSnapshot(null, "legacy", "1", 1, 60000, 4)) {
            snapshot.putById(1, new byte[]{'{', '}'});
            Thread.currentThread().interrupt();
            try {
                assertThrows(RedisCacheException.class, snapshot::publish);
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
            assertThrows(RedisCacheException.class, snapshot::publish);
        }
    }

    @Test
    void legacySnapshotRejectsDirectBeforeProducerAndCannotPublishAfterCaughtFailure() {
        try (var snapshot = new VersionedJsonSnapshot(null, "legacy", "1", 1, 60000, 2)) {
            var calls = new AtomicInteger();
            DirectJsonWriter<String> writer = (value, out, offset) -> {
                calls.incrementAndGet();
                return 2;
            };
            assertFalse(snapshot.supportsDirectWrites());
            assertThrows(RedisCacheException.class,
                    () -> snapshot.putByIdDirect(1, "{}", writer, ByteBuffer.allocateDirect(16)));
            assertEquals(0, calls.get());
            assertThrows(RedisCacheException.class, () -> snapshot.putMeta("{}"));
            assertThrows(RedisCacheException.class, snapshot::publish);
        }
    }

    @Test
    void byteArrayPathRemainsAvailableWithoutDirectOptIn() {
        try (var snapshot = new VersionedJsonSnapshot(null, "legacy", "1", 1, 60000, 4)) {
            snapshot.putById(1, new byte[]{'{', '}'});
            snapshot.putIndex("number", "one", new byte[]{'{', '}'});
            snapshot.putMeta("{}");
            assertFalse(snapshot.supportsDirectWrites());
            assertFalse(snapshot.supportsPlanWrites());
        }
    }

    @Test
    void legacySnapshotRejectsPlanBeforeCallbackAndPoisonsCaughtFailure() {
        for (int kind = 0; kind < 3; kind++) {
            try (var snapshot = new VersionedJsonSnapshot(null, "legacy", "1", 1, 60000, 4)) {
                var calls = new AtomicInteger();
                VersionedJsonSnapshot.PlanPacketProducer producer = sink -> calls.incrementAndGet();
                int selected = kind;
                assertThrows(RedisCacheException.class, () -> {
                    switch (selected) {
                        case 0 -> snapshot.putByIdPlan(1, producer);
                        case 1 -> snapshot.putIndexPlan("segment", "one", producer);
                        default -> snapshot.putMetaPlan(producer);
                    }
                });
                assertEquals(0, calls.get());
                assertThrows(RedisCacheException.class, () -> snapshot.putMeta("{}"));
                assertThrows(RedisCacheException.class, snapshot::publish);
            }
        }
    }
}
