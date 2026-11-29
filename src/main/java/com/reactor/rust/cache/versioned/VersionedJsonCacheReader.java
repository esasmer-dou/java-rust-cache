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
    private final CacheFreshness freshness;
    private final AtomicReference<Version> cached = new AtomicReference<>(emptyVersion());
    private final AtomicReference<Refresh> refresh = new AtomicReference<>();
    private volatile int deferredPlan;
    private record Version(String prefix, String idPrefix, String metaKey,
                           long untilMillis, long freshUntilMillis) {}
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
        this.freshness = freshness;
    }

    public CacheReadResult getById(long id) {
        Version version = currentVersion();
        if (version == null) {
            return CacheReadResult.cacheNotReady();
        }
        if (stale(version) && !freshness.serveStale()) return CacheReadResult.stale();
        byte[] bytes = cache.getBytes(version.idPrefix() + id);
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
        return readAsync(version, indexKey(version, name, value));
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
            return reader.readAsync(version, key(version, value));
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

    private Version currentVersion() {
        Version version = cachedVersion();
        return version == null ? refreshVersion(System.currentTimeMillis()) : version;
    }

    private Version cachedVersion() {
        Version version = cached.get();
        return version.prefix() != null && System.currentTimeMillis() < version.untilMillis() ? version : null;
    }

    private CompletableFuture<Version> currentVersionAsync() {
        if (versionCacheMillis == 0) return loadVersionAsync();
        for (;;) {
            Version observed = cached.get();
            if (observed.prefix() != null && System.currentTimeMillis() < observed.untilMillis()) {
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
                    bytes == null ? null : new String(bytes, StandardCharsets.UTF_8), System.currentTimeMillis()));
        } catch (RuntimeException error) {
            return CompletableFuture.failedFuture(error);
        }
    }

    private Version refreshVersion(long now) {
        return versionCacheMillis == 0 ? loadVersion(now) : refreshCachedVersion();
    }

    // Only an expired version takes this lock; data reads never hold it.
    private synchronized Version refreshCachedVersion() {
        long now = System.currentTimeMillis();
        Version version = cached.get();
        if (version.prefix() != null && now < version.untilMillis()) return version;
        version = loadVersion(now);
        cached.set(version == null ? emptyVersion() : version);
        return version;
    }

    private Version loadVersion(long now) {
        return version(cache.getString(currentKey), now);
    }

    private Version version(String encoded, long now) {
        String value = VersionedJsonKeys.decodeCurrentVersion(encoded);
        if (value == null) return null;
        long freshUntil = freshness.freshUntilMillis(value, now);
        long until = now > Long.MAX_VALUE - versionCacheMillis ? Long.MAX_VALUE : now + versionCacheMillis;
        String prefix = namespace + ":v:" + value;
        return new Version(prefix, prefix + ":id:", prefix + ":meta", until, freshUntil);
    }
}
