package com.reactor.rust.cache.versioned;

import com.reactor.rust.cache.api.CacheReadResult;
import java.time.Clock;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class L1VersionedJsonAsyncReaderTest {
    @Test
    void pendingIoDoesNotBlockCallerAndL1HitsDoNotFetchRedisAgain() {
        var source = new Source();
        try (var reader = reader(source)) {
            var pending = reader.getByIdAsync(1);
            assertFalse(pending.isDone());
            source.pointer.complete(Optional.of("1000-1"));
            assertFalse(pending.isDone());
            source.data.complete(CacheReadResult.hit(new byte[]{42}));
            byte[] bytes = pending.join().bytes();
            bytes[0] = 99;
            assertArrayEquals(new byte[]{42}, reader.getByIdAsync(1).join().bytes());
            assertEquals(1, source.fetches.get());
            assertEquals(1, source.polls.get());
        }
    }

    @Test
    void invalidationAndCloseFenceLateDataWithoutPinningSlab() {
        for (boolean close : new boolean[]{false, true}) {
            var source = new Source();
            try (var reader = reader(source)) {
                var pending = reader.getByIdAsync(1);
                source.pointer.complete(Optional.of("1000-1"));
                if (close) reader.close(); else reader.invalidateVersionCache();
                source.data.complete(CacheReadResult.hit(new byte[]{42}));
                assertTrue(pending.join().isCacheNotReady());
            }
        }
    }

    @Test
    void cancellationDoesNotLeaveAnOwnedBorrowAndFailureIsNotFallback() {
        var source = new Source();
        try (var reader = reader(source)) {
            var pending = reader.getByIdAsync(1);
            source.pointer.complete(Optional.of("1000-1"));
            assertTrue(pending.cancel(false));
            source.data.complete(CacheReadResult.hit(new byte[]{42}));
            assertArrayEquals(new byte[]{42}, reader.getByIdAsync(1).join().bytes());
        }
        source = new Source();
        try (var reader = reader(source)) {
            var pending = reader.getMetaAsync();
            source.pointer.completeExceptionally(new IllegalStateException("redis unavailable"));
            assertEquals("redis unavailable", assertThrows(CompletionException.class, pending::join).getCause().getMessage());
            assertEquals(0, source.fetches.get());
        }
    }

    private static L1VersionedJsonCacheReader reader(Source source) {
        return new L1VersionedJsonCacheReader(source, "ns", 60_000, CacheFreshness.DISABLED,
                VersionedL1CacheTest.options(128, 0), Clock.systemUTC());
    }

    private static final class Source implements VersionedRedisSource {
        final CompletableFuture<Optional<String>> pointer = new CompletableFuture<>();
        final CompletableFuture<CacheReadResult> data = new CompletableFuture<>();
        final AtomicInteger polls = new AtomicInteger(), fetches = new AtomicInteger();
        @Override public Optional<String> getString(String key) { throw new AssertionError("Blocking pointer fallback"); }
        @Override public CacheReadResult getVersionedJson(String key, String prefix, String id) {
            throw new AssertionError("Blocking payload fallback");
        }
        @Override public CompletableFuture<Optional<String>> getStringAsync(String key) {
            polls.incrementAndGet(); return pointer;
        }
        @Override public CompletableFuture<CacheReadResult> getVersionedJsonAsync(String key, String prefix, String id) {
            fetches.incrementAndGet(); return data;
        }
    }
}
