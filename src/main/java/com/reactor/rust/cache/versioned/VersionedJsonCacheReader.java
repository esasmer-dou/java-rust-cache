package com.reactor.rust.cache.versioned;

import com.reactor.rust.cache.api.CacheReadResult;
import com.reactor.rust.cache.api.DeferredCacheRead;
import com.reactor.rust.cache.core.RustCache;

import java.util.Objects;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

public final class VersionedJsonCacheReader {

    private final RustCache cache;
    private final String namespace;
    private final String currentKey;
    private final long versionCacheMillis;
    private final long versionCacheNanos;
    private final CacheFreshness freshness;
    private final AtomicReference<Version> cached = new AtomicReference<>(emptyVersion());
    private final AtomicReference<Refresh> refresh = new AtomicReference<>();
    private volatile int deferredPlan;
    private record Version(String prefix, String idPrefix, String metaKey,
                           long observedNanos, long freshUntilMillis) {}
    private record Refresh(Version observed, CompletableFuture<Version> future) {}

    private static Version emptyVersion() { return new Version(null, null, null, 0, 0); }

    public static VersionedJsonCacheReader create(RustCache cache, String namespace) {
        return create(cache, namespace, VersionedJsonKeys.DEFAULT_VERSION_CACHE_MILLIS);
    }

    public static VersionedJsonCacheReader create(
            RustCache cache,
            String namespace,
            long versionCacheMillis) {
        return new VersionedJsonCacheReader(
                Objects.requireNonNull(cache, "cache"),
                VersionedJsonKeys.normalizeNamespace(namespace),
                versionCacheMillis);
    }

    VersionedJsonCacheReader(RustCache cache, String namespace, long versionCacheMillis) {
        this(cache, namespace, versionCacheMillis, CacheFreshness.DISABLED);
    }

    public static VersionedJsonCacheReader create(RustCache cache, String namespace,
                                                  long versionCacheMillis, CacheFreshness freshness) {
        return new VersionedJsonCacheReader(Objects.requireNonNull(cache),
                VersionedJsonKeys.normalizeNamespace(namespace), versionCacheMillis, Objects.requireNonNull(freshness));
    }

    private VersionedJsonCacheReader(RustCache cache, String namespace, long versionCacheMillis, CacheFreshness freshness) {
        this.cache = cache;
        this.namespace = namespace;
        this.currentKey = VersionedJsonKeys.currentKey(namespace);
        this.versionCacheMillis = VersionedJsonKeys.requireVersionCacheMillis(versionCacheMillis);
        this.versionCacheNanos = this.versionCacheMillis == 0 ? 0L
                : (this.versionCacheMillis > Long.MAX_VALUE / 1_000_000L ? Long.MAX_VALUE : this.versionCacheMillis * 1_000_000L);
        this.freshness = freshness;
    }

    public CacheReadResult getById(long id) {
        Version version = currentVersion();
        if (version == null) {
            return CacheReadResult.cacheNotReady();
        }
        if (stale(version) && !freshness.serveStale()) return CacheReadResult.stale();
        byte[] bytes = cache.getBytes(version.idPrefix().concat(Long.toString(id)));
        return result(bytes, version);
    }

    public DeferredCacheRead prepareById(long id) {
        return DeferredCacheRead.versionedById(cache, deferredPlan(), id);
    }

    public DeferredCacheRead prepareMeta() {
        return prepareSuffix(":meta");
    }

    private DeferredCacheRead prepareSuffix(String suffix) {
        return DeferredCacheRead.versioned(cache, deferredPlan(), suffix);
    }

    private int deferredPlan() {
        int plan = deferredPlan;
        if (plan != 0) return plan;
        synchronized (this) {
            if (deferredPlan == 0) deferredPlan = cache.registerDeferredVersion(namespace, versionCacheMillis,
                    freshness.maxAgeMillis(), freshness.serveStale());
            return deferredPlan;
        }
    }

    /** Redis I/O runs on the bounded native runtime, not the caller's JNI worker. */
    public CompletableFuture<CacheReadResult> getByIdAsync(long id) {
        Version version = cachedVersion();
        return version == null ? currentVersionAsync().thenCompose(v -> readByIdAsync(v, id))
                : readByIdAsync(version, id);
    }

    private CompletableFuture<CacheReadResult> readByIdAsync(Version version, long id) {
        if (version == null) return CompletableFuture.completedFuture(CacheReadResult.cacheNotReady());
        return readAsync(version, version.idPrefix().concat(Long.toString(id)));
    }

    public CompletableFuture<CacheReadResult> getIndexAsync(String name, String value) {
        Version version = cachedVersion();
        return version == null ? currentVersionAsync().thenCompose(v -> readIndexAsync(v, name, value))
                : readIndexAsync(version, name, value);
    }

    private CompletableFuture<CacheReadResult> readIndexAsync(Version version, String name, String value) {
        if (version == null) return CompletableFuture.completedFuture(CacheReadResult.cacheNotReady());
        if (stale(version) && !freshness.serveStale()) return CompletableFuture.completedFuture(CacheReadResult.stale());
        return readAsyncChecked(version, indexKey(version, name, value));
    }

    public CompletableFuture<CacheReadResult> getMetaAsync() {
        Version version = cachedVersion();
        return version == null ? currentVersionAsync().thenCompose(this::readMetaAsync) : readMetaAsync(version);
    }

    private CompletableFuture<CacheReadResult> readMetaAsync(Version version) {
        if (version == null) return CompletableFuture.completedFuture(CacheReadResult.cacheNotReady());
        return readAsync(version, version.metaKey());
    }

    private CompletableFuture<CacheReadResult> readAsync(Version version, String key) {
        if (stale(version) && !freshness.serveStale()) return CompletableFuture.completedFuture(CacheReadResult.stale());
        return readAsyncChecked(version, key);
    }

    private CompletableFuture<CacheReadResult> readAsyncChecked(Version version, String key) {
        return cache.getBytesAsync(key).thenApply(bytes -> result(bytes, version));
    }

    public CacheReadResult getIndex(String indexName, String indexValue) {
        Version version = currentVersion();
        if (version == null) {
            return CacheReadResult.cacheNotReady();
        }
        if (stale(version) && !freshness.serveStale()) return CacheReadResult.stale();
        byte[] bytes = cache.getBytes(indexKey(version, indexName, indexValue));
        return result(bytes, version);
    }

    private static String indexKey(Version version, String name, String value) {
        return version.prefix() + ":idx:"
                + VersionedJsonKeys.sanitize(name) + ":" + VersionedJsonKeys.sanitize(value);
    }

    /** Binds a constant index name without changing validation or freshness ordering. */
    public BoundIndex bindIndex(String indexName) {
        return new BoundIndex(this, indexName);
    }

    public static final class BoundIndex {
        private final VersionedJsonCacheReader reader;
        private final String name;
        private final String suffix;
        private volatile IndexPrefix cachedPrefix;

        private record IndexPrefix(String versionPrefix, String keyPrefix) {}

        private BoundIndex(VersionedJsonCacheReader reader, String name) {
            this.reader = reader;
            this.name = name;
            this.suffix = VersionedJsonKeys.boundIndexSuffix(name);
        }

        public final CacheReadResult get(String value) {
            Version version = reader.currentVersion();
            if (version == null) return CacheReadResult.cacheNotReady();
            if (reader.stale(version) && !reader.freshness.serveStale()) return CacheReadResult.stale();
            return reader.result(reader.cache.getBytes(key(version, value)), version);
        }

        public DeferredCacheRead prepare(String value) {
            // Preserve the original not-ready/stale-before-validation ordering for invalid key parts.
            String keySuffix;
            try {
                keySuffix = (suffix != null ? suffix : ":idx:" + VersionedJsonKeys.sanitize(name) + ":")
                        .concat(VersionedJsonKeys.sanitize(value));
            } catch (IllegalArgumentException invalid) {
                Version version = reader.currentVersion();
                if (version == null) return DeferredCacheRead.ready(CacheReadResult.cacheNotReady());
                if (reader.stale(version) && !reader.freshness.serveStale()) return DeferredCacheRead.ready(CacheReadResult.stale());
                throw invalid;
            }
            return reader.prepareSuffix(keySuffix);
        }

        public CompletableFuture<CacheReadResult> getAsync(String value) {
            Version version = reader.cachedVersion();
            return version == null ? reader.currentVersionAsync().thenCompose(v -> readAsync(v, value))
                    : readAsync(version, value);
        }

        private CompletableFuture<CacheReadResult> readAsync(Version version, String value) {
            if (version == null) return CompletableFuture.completedFuture(CacheReadResult.cacheNotReady());
            if (reader.stale(version) && !reader.freshness.serveStale()) return CompletableFuture.completedFuture(CacheReadResult.stale());
            return reader.readAsyncChecked(version, key(version, value));
        }

        private String key(Version version, String value) {
            if (suffix == null) return indexKey(version, name, value);
            String prefix = version.prefix();
            IndexPrefix cached = cachedPrefix;
            if (cached == null || !prefix.equals(cached.versionPrefix())) {
                cached = new IndexPrefix(prefix, prefix.concat(suffix));
                cachedPrefix = cached;
            }
            return cached.keyPrefix().concat(VersionedJsonKeys.sanitize(value));
        }
    }

    public CacheReadResult getMeta() {
        Version version = currentVersion();
        if (version == null) {
            return CacheReadResult.cacheNotReady();
        }
        if (stale(version) && !freshness.serveStale()) return CacheReadResult.stale();
        byte[] bytes = cache.getBytes(version.metaKey());
        return result(bytes, version);
    }

    public synchronized void invalidateVersionCache() {
        cached.set(emptyVersion());
        if (deferredPlan != 0) cache.invalidateDeferredVersion(deferredPlan);
    }

    private CacheReadResult result(byte[] bytes, Version version) {
        if (bytes == null) return CacheReadResult.miss();
        if (!stale(version)) return CacheReadResult.hit(bytes);
        return freshness.serveStale() ? CacheReadResult.staleHit(bytes) : CacheReadResult.stale();
    }

    private boolean stale(Version version) {
        return freshness.maxAgeMillis() != 0 && System.currentTimeMillis() > version.freshUntilMillis();
    }

    private boolean isCacheValid(Version version, long nowNanos) {
        if (version.prefix() == null || versionCacheNanos == 0) return false;
        if (versionCacheNanos == Long.MAX_VALUE) return true;
        long elapsed = nowNanos - version.observedNanos();
        return elapsed >= 0 && elapsed < versionCacheNanos;
    }

    private Version currentVersion() {
        Version version = cachedVersion();
        return version == null ? refreshVersion() : version;
    }

    private Version cachedVersion() {
        if (versionCacheNanos == 0) return null;
        Version version = cached.get();
        return isCacheValid(version, System.nanoTime()) ? version : null;
    }

    private CompletableFuture<Version> currentVersionAsync() {
        if (versionCacheNanos == 0) return loadVersionAsync();
        for (;;) {
            Version observed = cached.get();
            if (isCacheValid(observed, System.nanoTime())) {
                return CompletableFuture.completedFuture(observed);
            }
            Refresh active = refresh.get();
            if (active != null && active.observed() == observed) return active.future();
            Refresh next = new Refresh(observed, new CompletableFuture<>());
            if (!refresh.compareAndSet(active, next)) continue;
            loadVersionAsync().whenComplete((loaded, error) -> {
                // An invalidation or newer observation must not be overwritten by an old I/O completion.
                boolean published = error == null && cached.compareAndSet(observed, loaded == null ? emptyVersion() : loaded);
                refresh.compareAndSet(next, null);
                if (error != null) next.future().completeExceptionally(error);
                else next.future().complete(published ? loaded : cachedVersion());
            });
            return next.future();
        }
    }

    private CompletableFuture<Version> loadVersionAsync() {
        try {
            return cache.getBytesAsync(currentKey).thenApply(bytes -> version(
                    bytes == null ? null : new String(bytes, StandardCharsets.UTF_8)));
        } catch (RuntimeException error) {
            return CompletableFuture.failedFuture(error);
        }
    }

    private Version refreshVersion() {
        return versionCacheNanos == 0 ? loadVersion() : refreshCachedVersion();
    }

    // Only an expired version takes this lock; data reads never hold it.
    private synchronized Version refreshCachedVersion() {
        Version version = cached.get();
        if (isCacheValid(version, System.nanoTime())) return version;
        version = loadVersion();
        cached.set(version == null ? emptyVersion() : version);
        return version;
    }

    private Version loadVersion() {
        return version(cache.getString(currentKey));
    }

    private Version version(String encoded) {
        String value = VersionedJsonKeys.decodeCurrentVersion(encoded);
        if (value == null) return null;
        long nowNanos = System.nanoTime();
        long freshUntil = freshness.maxAgeMillis() == 0 ? Long.MAX_VALUE
                : freshness.freshUntilMillis(value, System.currentTimeMillis());
        String prefix = namespace + ":v:" + value;
        return new Version(prefix, prefix + ":id:", prefix + ":meta", nowNanos, freshUntil);
    }
}
