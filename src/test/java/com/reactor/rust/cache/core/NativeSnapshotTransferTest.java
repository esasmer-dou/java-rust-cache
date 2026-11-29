package com.reactor.rust.cache.core;

import com.reactor.rust.cache.api.CacheReadResult;
import com.reactor.rust.cache.api.CacheReadSnapshot;
import com.reactor.rust.cache.internal.nativebridge.NativeRedisBridge;
import com.reactor.rust.http.RawResponse;
import java.nio.ByteBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "reactor.cache.redis.integration", matches = "true")
class NativeSnapshotTransferTest {
    @Test void temporaryBufferRemainsOwnedUntilNativeBodyIsDiscarded() {
        var releases = new AtomicInteger();
        var snapshot = new CacheReadSnapshot(CacheReadResult.Status.HIT, "1", 2) {
            protected ByteBuffer nativeBuffer() {
                return ByteBuffer.allocateDirect(2).put(0, (byte) '{').put(1, (byte) '}');
            }
            protected void copyTo(ByteBuffer out, int offset) { fail("No copy expected"); }
            protected void release() { releases.incrementAndGet(); }
        };
        int id = snapshot.tryTransferNativeResponse();
        assertTrue(id > 0);
        snapshot.close();
        assertEquals(0, releases.get());
        RawResponse.ownedNativeResponse(id).close();
        snapshot.close();
        assertEquals(1, releases.get());
    }

    @Test void rejectsPinnedRegistrationWithoutTheOwnerRetainingTheBuffer() {
        var snapshot = new DirectSnapshot(null, null);
        assertThrows(RedisCacheException.class, () -> NativeRedisBridge.borrowedPinnedSnapshotResponse(
                ByteBuffer.allocateDirect(2), 0, 2, snapshot));
        assertEquals(0, snapshot.releases.get());
        snapshot.close();
        assertEquals(1, snapshot.releases.get());
    }

    @Test void nativeBodyRetainsLeaseUntilExactlyOneClose() {
        var snapshot = new DirectSnapshot(null, null);
        int id = snapshot.tryTransferNativeResponse();
        assertTrue(id > 0);
        assertThrows(IllegalStateException.class, () -> snapshot.writeTo(ByteBuffer.allocate(8), 0));
        assertThrows(IllegalStateException.class, snapshot::tryTransferNativeResponse);
        snapshot.close();
        assertEquals(0, snapshot.releases.get());
        var response = RawResponse.ownedNativeResponse(id);
        assertEquals(0, response.getBody().length);
        response.close();
        response.close();
        snapshot.close();
        assertEquals(1, snapshot.releases.get());
    }

    @Test void concurrentCloseCannotRevokeRegisteredBody() throws Exception {
        var entered = new CountDownLatch(1);
        var proceed = new CountDownLatch(1);
        var snapshot = new DirectSnapshot(entered, proceed);
        var id = new AtomicInteger();
        Thread transfer = Thread.ofPlatform().start(() -> id.set(snapshot.tryTransferNativeResponse()));
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        snapshot.close();
        proceed.countDown();
        transfer.join(5000);
        assertFalse(transfer.isAlive());
        assertTrue(id.get() > 0);
        assertEquals(0, snapshot.releases.get());
        RawResponse.ownedNativeResponse(id.get()).close();
        assertEquals(1, snapshot.releases.get());
    }

    @Test void rejectsInvalidRangesBeforeAcquiringOwnership() {
        var snapshot = new DirectSnapshot(null, null);
        assertThrows(RedisCacheException.class, () -> NativeRedisBridge.borrowedSnapshotResponse(
                ByteBuffer.allocateDirect(4), 3, 2, snapshot));
        assertEquals(0, snapshot.releases.get());
        snapshot.close();
        assertEquals(1, snapshot.releases.get());
    }

    @Test void unsupportedSnapshotPreservesCopyPath() {
        var snapshot = new CacheReadSnapshot(CacheReadResult.Status.HIT, "1", 2) {
            protected void copyTo(ByteBuffer out, int offset) { out.putShort(offset, (short) 0x7b7d); }
            protected void release() {}
        };
        assertEquals(0, snapshot.tryTransferNativeResponse());
        assertEquals(2, snapshot.writeTo(ByteBuffer.allocate(2), 0));
        snapshot.close();
    }

    @Test void transferValidationFailureReleasesLeaseExactlyOnce() {
        var releases = new AtomicInteger();
        var snapshot = new CacheReadSnapshot(CacheReadResult.Status.HIT, "1", 2) {
            protected ByteBuffer nativeBuffer() { return ByteBuffer.allocateDirect(4); }
            protected int nativeOffset() { return 3; }
            protected void copyTo(ByteBuffer out, int offset) { fail("No copy expected"); }
            protected void release() { releases.incrementAndGet(); }
        };
        assertThrows(RedisCacheException.class, snapshot::tryTransferNativeResponse);
        snapshot.close();
        assertEquals(1, releases.get());
        assertThrows(IllegalStateException.class, () -> snapshot.writeTo(ByteBuffer.allocate(8), 0));
    }

    @Test void failedRegistrationReleasesEarlyCallbackExactlyOnce() {
        var responses = new ArrayList<RawResponse>();
        try {
            for (int index = 0; index < 4096; index++) {
                var snapshot = new DirectSnapshot(null, null);
                int id = snapshot.tryTransferNativeResponse();
                assertTrue(id > 0);
                responses.add(RawResponse.ownedNativeResponse(id));
            }
            var rejected = new DirectSnapshot(null, null);
            assertThrows(RedisCacheException.class, rejected::tryTransferNativeResponse);
            assertEquals(1, rejected.releases.get());
            rejected.close();
            assertEquals(1, rejected.releases.get());
            assertThrows(IllegalStateException.class, () -> rejected.writeTo(ByteBuffer.allocate(8), 0));
        } finally {
            responses.forEach(RawResponse::close);
        }
    }

    @Test void transferExceptionAfterCloseReleasesOutsideTheStateLock() {
        var releases = new AtomicInteger();
        var snapshot = new CacheReadSnapshot(CacheReadResult.Status.HIT, "1", 2) {
            protected ByteBuffer nativeBuffer() { close(); throw new IllegalStateException("cancelled"); }
            protected void copyTo(ByteBuffer out, int offset) { fail("No copy expected"); }
            protected void release() {
                assertFalse(Thread.holdsLock(this));
                releases.incrementAndGet();
            }
        };
        assertThrows(IllegalStateException.class, snapshot::tryTransferNativeResponse);
        snapshot.close();
        assertEquals(1, releases.get());
    }

    private static final class DirectSnapshot extends CacheReadSnapshot {
        final AtomicInteger releases = new AtomicInteger();
        private final ByteBuffer buffer = ByteBuffer.allocateDirect(8);
        private final CountDownLatch entered, proceed;
        DirectSnapshot(CountDownLatch entered, CountDownLatch proceed) {
            super(CacheReadResult.Status.HIT, "1", 2);
            this.entered = entered;
            this.proceed = proceed;
            buffer.put(3, (byte) '{').put(4, (byte) '}');
        }
        protected ByteBuffer nativeBuffer() {
            if (entered != null) {
                entered.countDown();
                try { if (!proceed.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out"); }
                catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new IllegalStateException(error); }
            }
            return buffer;
        }
        protected int nativeOffset() { return 3; }
        protected void copyTo(ByteBuffer out, int offset) { out.put(offset, buffer, 3, 2); }
        protected void release() { releases.incrementAndGet(); }
    }
}
