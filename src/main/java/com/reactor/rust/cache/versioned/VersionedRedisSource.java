package com.reactor.rust.cache.versioned;

import com.reactor.rust.cache.api.CacheReadResult;
import com.reactor.rust.cache.core.RustCache;
import java.util.Optional;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

/** Test seam for the opt-in reader only. dataKeyPrefix already contains the observed snapshot version. */
interface VersionedRedisSource {
    Optional<String> getString(String key);
    CacheReadResult getVersionedJson(String versionKey, String dataKeyPrefix, String id);
    default CompletableFuture<Optional<String>> getStringAsync(String key) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("Async Redis source not configured"));
    }
    default CompletableFuture<CacheReadResult> getVersionedJsonAsync(String versionKey, String dataKeyPrefix, String id) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("Async Redis source not configured"));
    }

    default boolean returnsOwnedBytes() { return false; }

    static VersionedRedisSource nativeSource(RustCache cache) {
        return new VersionedRedisSource() {
            @Override public boolean returnsOwnedBytes() { return true; }
            @Override public Optional<String> getString(String key) { return Optional.ofNullable(cache.getString(key)); }
            @Override public CacheReadResult getVersionedJson(String versionKey, String dataKeyPrefix, String id) {
                byte[] value = cache.getBytes(dataKeyPrefix + id);
                return value == null ? CacheReadResult.miss() : CacheReadResult.hit(value);
            }
            @Override public CompletableFuture<Optional<String>> getStringAsync(String key) {
                return cache.getBytesAsync(key).thenApply(bytes -> bytes == null ? Optional.empty()
                        : Optional.of(new String(bytes, StandardCharsets.UTF_8)));
            }
            @Override public CompletableFuture<CacheReadResult> getVersionedJsonAsync(String versionKey, String dataKeyPrefix, String id) {
                return cache.getBytesAsync(dataKeyPrefix + id).thenApply(bytes -> bytes == null
                        ? CacheReadResult.miss() : CacheReadResult.hit(bytes));
            }
        };
    }
}
