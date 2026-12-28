package com.reactor.rust.cache.versioned;

import com.reactor.rust.cache.api.CacheReadResult;
import com.reactor.rust.cache.api.CacheReadSnapshot;
import com.reactor.rust.cache.core.RustCache;
import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CompletableFuture;

/**
 * Explicit L1 opt-in, leaving VersionedJsonCacheReader and generated/default reader paths unchanged.
 * Pointer polling is bounded by versionCacheMillis, not a Redis linearizability guarantee. Concurrent
 * expired callers poll independently, at most once per call. Source errors propagate; no hidden
 * stale-on-error/retry policy, single-flight wait or refresh-contention rejection.
 */
public final class L1VersionedJsonCacheReader implements AutoCloseable {
    private record Version(String value, long epoch, Object generation, long observedAt, long until, long freshUntil,
                           String idPrefix, String idxPrefix, String metaPrefix) {}
    private static final Version CLOSED = new Version(null, -1, null, 0, 0, 0, null, null, null);
    private volatile VersionedRedisSource source;
    private final String namespace, versionKey;
    private final long versionCacheMillis;
    private final CacheFreshness freshness;
    private final Clock clock;
    private final boolean systemClock;
    private final VersionedL1Cache l1;
    private final AtomicReference<Version> version = new AtomicReference<>(
            new Version(null, 1, new Object(), 0, 0, 0, null, null, null));

    /** Pre-sanitized secondary index handle avoiding per-call index-name validation and hash recomputation. */
    public static final class BoundIndex {
        private final L1VersionedJsonCacheReader owner;
        private final String sanitizedName;
        private final int nameHashPrefix;

        private BoundIndex(L1VersionedJsonCacheReader owner, String sanitizedName) {
            this.owner = owner;
            this.sanitizedName = sanitizedName;
            this.nameHashPrefix = 31 * sanitizedName.hashCode() + ':';
        }

        public void get(String indexValue, VersionedL1Cache.Lease target) {
            String value = VersionedJsonKeys.sanitize(indexValue);
            owner.read(indexHashWithPrefix(nameHashPrefix, value), sanitizedName, value, "idx:",
                    Objects.requireNonNull(target, "target"), false);
        }

        public CacheReadResult get(String indexValue) {
            String value = VersionedJsonKeys.sanitize(indexValue);
            return (CacheReadResult) owner.read(indexHashWithPrefix(nameHashPrefix, value),
                    sanitizedName, value, "idx:", null, false);
        }

        public CacheReadSnapshot snapshot(String indexValue) {
            String value = VersionedJsonKeys.sanitize(indexValue);
            return (CacheReadSnapshot) owner.read(indexHashWithPrefix(nameHashPrefix, value),
                    sanitizedName, value, "idx:", null, true);
        }
    }

    public static L1VersionedJsonCacheReader create(RustCache cache, String namespace, long versionCacheMillis,
                                                   CacheFreshness freshness, VersionedL1Cache.Options options) {
        return new L1VersionedJsonCacheReader(VersionedRedisSource.nativeSource(Objects.requireNonNull(cache, "cache")),
                namespace, versionCacheMillis, freshness, options);
    }

    private L1VersionedJsonCacheReader(VersionedRedisSource source, String namespace, long versionCacheMillis,
                                       CacheFreshness freshness, VersionedL1Cache.Options options) {
        this.source = Objects.requireNonNull(source, "source");
        this.namespace = VersionedJsonKeys.normalizeNamespace(namespace);
        versionKey = VersionedJsonKeys.currentKey(this.namespace);
        this.versionCacheMillis = VersionedJsonKeys.requireVersionCacheMillis(versionCacheMillis);
        this.freshness = Objects.requireNonNull(freshness, "freshness");
        this.clock = null;
        this.systemClock = true;
        l1 = new VersionedL1Cache(options);
    }

    L1VersionedJsonCacheReader(VersionedRedisSource source, String namespace, long versionCacheMillis,
                              CacheFreshness freshness, VersionedL1Cache.Options options, Clock clock) {
        this.source = Objects.requireNonNull(source, "source");
        this.namespace = VersionedJsonKeys.normalizeNamespace(namespace);
        versionKey = VersionedJsonKeys.currentKey(this.namespace);
        this.versionCacheMillis = VersionedJsonKeys.requireVersionCacheMillis(versionCacheMillis);
        this.freshness = Objects.requireNonNull(freshness, "freshness");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.systemClock = false;
        l1 = new VersionedL1Cache(options);
    }

    private long nowMillis() {
        return systemClock ? System.currentTimeMillis() : clock.millis();
    }

    public BoundIndex bindIndex(String indexName) {
        return new BoundIndex(this, VersionedJsonKeys.sanitize(indexName));
    }

    public VersionedL1Cache.Lease newLease() { return l1.newLease(); }
    public long l1Hits() { return l1.hitCount(); }
    public long l1Misses() { return l1.missCount(); }
    public long l1ActiveBorrows() { return l1.activeBorrows(); }
    public long epoch() { return l1.epoch(); }
    public VersionedL1Cache.Options options() { return l1.options(); }

    /** No key String is constructed on a hit. Lease must be created/used/closed on the same thread. */
    public void getById(long id, VersionedL1Cache.Lease target) {
        read(id, null, null, null, Objects.requireNonNull(target, "target"), false);
    }

    public void getIndex(String indexName, String indexValue, VersionedL1Cache.Lease target) {
        String name = VersionedJsonKeys.sanitize(indexName);
        String value = VersionedJsonKeys.sanitize(indexValue);
        read(indexHash(name, value), name, value, "idx:", Objects.requireNonNull(target, "target"), false);
    }

    public void getMeta(VersionedL1Cache.Lease target) {
        read("meta".hashCode(), "meta", null, "", Objects.requireNonNull(target, "target"), false);
    }

    /** Legacy results own a fresh payload copy. Their mutable bytes() cannot corrupt slab contents. */
    public CacheReadResult getById(long id) {
        return (CacheReadResult) read(id, null, null, null, null, false);
    }
    public CacheReadResult getIndex(String indexName, String value) {
        String name = VersionedJsonKeys.sanitize(indexName);
        String sanitizedValue = VersionedJsonKeys.sanitize(value);
        return (CacheReadResult) read(indexHash(name, sanitizedValue), name, sanitizedValue, "idx:", null, false);
    }
    public CacheReadResult getMeta() { return (CacheReadResult) read("meta".hashCode(), "meta", null, "", null, false); }

    /** Pins the immutable hit directly, without allocating an intermediate thread-confined lease. */
    public CacheReadSnapshot snapshotById(long id) {
        return (CacheReadSnapshot) read(id, null, null, null, null, true);
    }
    public CacheReadSnapshot snapshotIndex(String indexName, String value) {
        String name = VersionedJsonKeys.sanitize(indexName);
        String sanitized = VersionedJsonKeys.sanitize(value);
        return (CacheReadSnapshot) read(indexHash(name, sanitized), name, sanitized, "idx:", null, true);
    }
    public CacheReadSnapshot snapshotMeta() {
        return (CacheReadSnapshot) read("meta".hashCode(), "meta", null, "", null, true);
    }

    public CompletableFuture<CacheReadResult> getByIdAsync(long id) {
        return readAsync(id, null, null, null);
    }

    public CompletableFuture<CacheReadResult> getIndexAsync(String indexName, String value) {
        String name = VersionedJsonKeys.sanitize(indexName);
        String sanitized = VersionedJsonKeys.sanitize(value);
        return readAsync(indexHash(name, sanitized), name, sanitized, "idx:");
    }

    public CompletableFuture<CacheReadResult> getMetaAsync() {
        return readAsync("meta".hashCode(), "meta", null, "");
    }

    private static int indexHash(String name, String value) {
        return indexHashWithPrefix(31 * name.hashCode() + ':', value);
    }

    private static int indexHashWithPrefix(int hash, String value) {
        for (int i = 0; i < value.length(); i++) hash = 31 * hash + value.charAt(i);
        return hash;
    }

    private CompletableFuture<CacheReadResult> readAsync(long key, String text, String tail, String suffix) {
        Version observed = version.get();
        if (observed == CLOSED) return CompletableFuture.failedFuture(new IllegalStateException("L1 reader is closed"));
        long now = nowMillis();
        if (observed.value() != null && observed.epoch() == l1.epoch()
                && now >= observed.observedAt() && now < observed.until()) {
            return readAsync(observed, now, key, text, tail, suffix);
        }
        VersionedRedisSource remote = source;
        if (remote == null) return CompletableFuture.failedFuture(new IllegalStateException("L1 reader is closed"));
        return remote.getStringAsync(versionKey).thenApply(encoded -> observeVersion(observed, encoded.orElse(null)))
                .thenCompose(current -> readAsync(current, nowMillis(), key, text, tail, suffix));
    }

    private CompletableFuture<CacheReadResult> readAsync(Version observed, long now, long key, String text, String tail, String suffix) {
        if (observed.value() == null) return CompletableFuture.completedFuture(CacheReadResult.cacheNotReady());
        boolean expiredNow = stale(observed, now);
        if (expiredNow && !freshness.serveStale()) return CompletableFuture.completedFuture(CacheReadResult.stale());
        CacheReadResult.Status status = expiredNow ? CacheReadResult.Status.STALE_HIT : CacheReadResult.Status.HIT;
        boolean admissible = text == null || (long) text.length() + (tail == null ? 0 : 1L + tail.length()) <= options().maxKeyChars();
        if (admissible) {
            CacheReadResult hit = l1.copy(key, text, tail, observed.epoch(), now, status);
            if (hit != null) return CompletableFuture.completedFuture(hit);
        }
        VersionedRedisSource remote = source;
        if (remote == null) return CompletableFuture.failedFuture(new IllegalStateException("L1 reader is closed"));
        String prefix = prefixFor(observed, text, suffix);
        String id = text == null ? Long.toString(key) : tail == null ? text : text + ':' + tail;
        return remote.getVersionedJsonAsync(versionKey, prefix, id).thenApply(result -> {
            if (!isCurrent(observed)) return CacheReadResult.cacheNotReady();
            long completedAt = nowMillis();
            boolean expired = stale(observed, completedAt) || result.isStale();
            if (expired && !freshness.serveStale()) return CacheReadResult.stale();
            if (!result.hit()) return result;
            CacheReadResult.Status delivered = expired ? CacheReadResult.Status.STALE_HIT : CacheReadResult.Status.HIT;
            byte[] bytes = Objects.requireNonNull(result.bytes(), "source hit bytes");
            if (admissible) {
                l1.storeAndBorrow(key, text, tail, observed.epoch(), completedAt, bytes, observed.value(), delivered, null);
            }
            if (!isCurrent(observed)) return CacheReadResult.cacheNotReady();
            return delivered == CacheReadResult.Status.HIT ? CacheReadResult.hit(bytes) : CacheReadResult.staleHit(bytes);
        });
    }

    private String prefixFor(Version observed, String text, String suffix) {
        if (text == null) return observed.idPrefix();
        if ("idx:".equals(suffix)) return observed.idxPrefix();
        if (suffix != null && suffix.isEmpty()) return observed.metaPrefix();
        return namespace + ":v:" + observed.value() + ':' + suffix;
    }

    private static Object deliver(String version, CacheReadResult.Status status, byte[] bytes,
                                  boolean ownedBytes, VersionedL1Cache.Lease target, boolean snapshot) {
        if (target != null) { target.result(version, status, bytes, ownedBytes); return null; }
        CacheReadResult result = switch (status) {
            case HIT -> CacheReadResult.hit(ownedBytes ? bytes : bytes.clone());
            case STALE_HIT -> CacheReadResult.staleHit(ownedBytes ? bytes : bytes.clone());
            case STALE -> CacheReadResult.stale();
            case MISS -> CacheReadResult.miss();
            case CACHE_NOT_READY -> CacheReadResult.cacheNotReady();
        };
        return snapshot ? CacheReadSnapshot.takeOwnership(result, version) : result;
    }

    private Object read(long key, String text, String tail, String suffix, VersionedL1Cache.Lease target,
                        boolean snapshot) {
        if (target != null) target.requireDetached();
        long now = nowMillis();
        Version previous = version.get();
        if (previous == CLOSED) throw new IllegalStateException("L1 reader is closed");
        Version observed;
        if (previous.value() != null && previous.epoch() == l1.epoch()
                && now >= previous.observedAt() && now < previous.until()) {
            observed = previous;
        } else {
            observed = pollVersion(previous);
            now = nowMillis();
        }
        if (observed == null || observed.value() == null) {
            return deliver(null, CacheReadResult.Status.CACHE_NOT_READY, null, true, target, snapshot);
        }
        boolean stale = stale(observed, now);
        if (stale && !freshness.serveStale()) {
            return deliver(observed.value(), CacheReadResult.Status.STALE, null, true, target, snapshot);
        }
        CacheReadResult.Status status = stale ? CacheReadResult.Status.STALE_HIT : CacheReadResult.Status.HIT;
        boolean admissibleKey = text == null
                || (long) text.length() + (tail == null ? 0 : 1L + tail.length()) <= options().maxKeyChars();
        if (admissibleKey) {
            if (snapshot) {
                CacheReadSnapshot hit = l1.snapshot(key, text, tail, observed.epoch(), now, observed.value(), status);
                if (hit != null) return hit;
            } else if (target == null) {
                CacheReadResult hit = l1.copy(key, text, tail, observed.epoch(), now, status);
                if (hit != null) return hit;
            } else if (l1.borrow(key, text, tail, observed.epoch(), now, observed.value(), status, target)) return null;
        }
        return readMiss(observed, key, text, tail, suffix, admissibleKey, target, snapshot);
    }

    private Object readMiss(Version observed, long key, String text, String tail, String suffix,
                            boolean admissibleKey, VersionedL1Cache.Lease target, boolean snapshot) {
        VersionedRedisSource remote = source;
        if (remote == null) throw new IllegalStateException("L1 reader is closed");
        boolean ownedBytes = remote.returnsOwnedBytes();
        String prefix = prefixFor(observed, text, suffix);
        String id = text == null ? Long.toString(key) : tail == null ? text : text + ':' + tail;
        CacheReadResult result = Objects.requireNonNull(remote.getVersionedJson(versionKey, prefix, id), "source result");
        if (!isCurrent(observed)) {
            return deliver(null, CacheReadResult.Status.CACHE_NOT_READY, null, true, target, snapshot);
        }
        long now = nowMillis();
        boolean stale = stale(observed, now) || result.isStale();
        if (stale && !freshness.serveStale()) {
            return deliver(observed.value(), CacheReadResult.Status.STALE, null, true, target, snapshot);
        }
        if (!result.hit()) return deliver(observed.value(), result.status(), null, true, target, snapshot);
        byte[] bytes = Objects.requireNonNull(result.bytes(), "source hit bytes");
        CacheReadResult.Status status = stale ? CacheReadResult.Status.STALE_HIT : CacheReadResult.Status.HIT;
        if (admissibleKey) {
            if (snapshot) {
                CacheReadSnapshot filled = l1.storeAndSnapshot(key, text, tail, observed.epoch(), now,
                        bytes, observed.value(), status);
                if (filled != null) return filled;
            } else if (l1.storeAndBorrow(key, text, tail, observed.epoch(), now, bytes, observed.value(), status, target)) {
                return target == null ? deliver(observed.value(), status, bytes, ownedBytes, null, false) : null;
            }
        }
        if (!isCurrent(observed)) {
            return deliver(null, CacheReadResult.Status.CACHE_NOT_READY, null, true, target, snapshot);
        }
        return deliver(observed.value(), status, bytes, ownedBytes, target, snapshot);
    }

    private boolean stale(Version observed, long now) {
        return freshness.maxAgeMillis() != 0
                && (now < observed.observedAt() || observed.freshUntil() == 0 || now > observed.freshUntil());
    }

    private boolean isCurrent(Version observed) {
        Version current = version.get();
        return current.generation() == observed.generation() && l1.epoch() == observed.epoch();
    }

    private static long nextEpoch(long epoch) {
        return epoch == Long.MAX_VALUE ? epoch : epoch + 1;
    }

    private Version pollVersion(Version previous) {
        VersionedRedisSource remote = source;
        if (remote == null) throw new IllegalStateException("L1 reader is closed");
        String encoded = remote.getString(versionKey).orElse(null);
        return observeVersion(previous, encoded);
    }

    private Version observeVersion(Version previous, String encoded) {
        long now = nowMillis();
        if (encoded != null && encoded.length() > 512) throw new IllegalStateException("Redis version exceeds bound");
        String value = VersionedJsonKeys.decodeCurrentVersion(encoded);
        if (value != null && value.isBlank()) value = null;
        if (value != null && value.length() > 256) throw new IllegalStateException("Redis version exceeds bound");
        long freshUntil = value == null ? 0 : freshness.freshUntilMillis(value, now);
        boolean changed = !Objects.equals(previous.value(), value) || now < previous.observedAt()
                || previous.freshUntil() != freshUntil;
        long nextEpoch = changed ? nextEpoch(previous.epoch()) : previous.epoch();
        long until = now > Long.MAX_VALUE - versionCacheMillis ? Long.MAX_VALUE : now + versionCacheMillis;
        String basePrefix = value == null ? null : namespace + ":v:" + value + ':';
        String idPrefix = basePrefix == null ? null : basePrefix + "id:";
        String idxPrefix = basePrefix == null ? null : basePrefix + "idx:";
        Version next = new Version(value, nextEpoch, changed ? new Object() : previous.generation(),
                now, until, freshUntil, idPrefix, idxPrefix, basePrefix);
        // Only a poll based on the still-current observation may publish. A slow loser cannot overwrite a winner.
        Version observed = version.compareAndSet(previous, next) ? next : version.get();
        if (observed == CLOSED) throw new IllegalStateException("L1 reader is closed");
        l1.advanceEpoch(observed.epoch());
        return observed;
    }

    /** Invalidates data in O(1) as well as forcing the next pointer refresh. */
    public void invalidateVersionCache() {
        for (;;) {
            Version old = version.get();
            if (old == CLOSED) return;
            Version next = new Version(null, nextEpoch(old.epoch()), new Object(), 0, 0, 0, null, null, null);
            if (version.compareAndSet(old, next)) {
                l1.advanceEpoch(next.epoch());
                return;
            }
        }
    }

    /** Does not close the supplied Redis client. Borrowed payloads remain valid until their owner closes the lease. */
    @Override public void close() { version.set(CLOSED); source = null; l1.close(); }
}
