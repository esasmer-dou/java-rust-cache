package com.reactor.rust.cache.api;

import java.nio.ByteBuffer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DeferredCacheReadTest {
    @Test void primitiveSnapshotFactoryValidatesPlanAndCacheWithoutNative() {
        assertThrows(IllegalArgumentException.class, () -> DeferredCacheRead.versionedById(null, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> DeferredCacheRead.versionedById(null, -1, 0));
        assertThrows(NullPointerException.class, () -> DeferredCacheRead.versionedById(null, 1, 0));
    }

    @Test void readyValueTransfersExactlyOnce() {
        var value = CacheReadResult.hit(new byte[]{1, 2});
        try (var read = DeferredCacheRead.ready(value)) {
            assertTrue(read.isReady());
            assertSame(value, read.takeValue());
            assertTrue(assertThrows(IllegalStateException.class, read::takeValue).getMessage().contains("one-pass"));
            assertThrows(IllegalStateException.class, () -> read.submit(1, 2, 3, false));
        }
    }

    @Test void cancellationReleasesBorrowButTransferDoesNot() {
        var cancelled = CacheReadSnapshot.takeOwnership(CacheReadResult.hit(new byte[]{7}));
        var read = DeferredCacheRead.ready(cancelled);
        read.close();
        read.close();
        assertThrows(IllegalStateException.class, () -> cancelled.writeTo(ByteBuffer.allocate(1), 0));
        assertThrows(IllegalStateException.class, read::takeValue);
        var transferred = CacheReadSnapshot.takeOwnership(CacheReadResult.hit(new byte[]{8}));
        try (var ready = DeferredCacheRead.ready(transferred)) { assertSame(transferred, ready.takeValue()); }
        assertEquals(1, transferred.writeTo(ByteBuffer.allocate(1), 0));
        transferred.close();
    }

    @Test void wrongConsumerDoesNotConsumeReadyRead() {
        try (var read = DeferredCacheRead.ready(CacheReadResult.miss())) {
            assertThrows(IllegalStateException.class, () -> read.submit(1, 2, 3, false));
            assertTrue(((CacheReadResult) read.takeValue()).isMiss());
        }
    }
}
