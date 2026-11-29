package com.reactor.rust.cache.api;

import com.reactor.rust.cache.core.RustCache;
import java.util.Objects;

/** Single-consumer read decision. Remote I/O starts only when a native HTTP policy accepts it. */
public final class DeferredCacheRead implements AutoCloseable {
    private final RustCache cache;
    private final String key;
    private final long id;
    private final long freshUntilMillis;
    private final boolean serveStale;
    private int versionPlan;
    private CacheReadValue ready;
    private boolean consumed;

    private DeferredCacheRead(RustCache cache, String key, long freshUntilMillis,
                              boolean serveStale, CacheReadValue ready) {
        this.cache = cache;
        this.key = key;
        this.id = 0;
        this.freshUntilMillis = freshUntilMillis;
        this.serveStale = serveStale;
        this.ready = ready;
    }

    private DeferredCacheRead(RustCache cache, int planId, long id) {
        this.cache = cache;
        this.key = null;
        this.id = id;
        this.freshUntilMillis = 0;
        this.serveStale = false;
        this.versionPlan = planId;
    }

    public static DeferredCacheRead ready(CacheReadValue value) {
        return new DeferredCacheRead(null, null, 0, false, Objects.requireNonNull(value, "value"));
    }

    public static DeferredCacheRead remote(RustCache cache, String key, long freshUntilMillis, boolean serveStale) {
        Objects.requireNonNull(cache, "cache");
        if (key == null || key.isBlank()) throw new IllegalArgumentException("key must not be blank");
        if (freshUntilMillis < 0) throw new IllegalArgumentException("freshUntilMillis must not be negative");
        return new DeferredCacheRead(cache, key, freshUntilMillis, serveStale, null);
    }

    public boolean isReady() { return cache == null; }

    /** The native HTTP future resolves both snapshot metadata and its data key. */
    public static DeferredCacheRead versioned(RustCache cache, int planId, String suffix) {
        if (planId <= 0) throw new IllegalArgumentException("planId must be positive");
        DeferredCacheRead read = remote(cache, suffix, 0, false);
        read.versionPlan = planId;
        return read;
    }

    public static DeferredCacheRead versionedById(RustCache cache, int planId, long id) {
        if (planId <= 0) throw new IllegalArgumentException("planId must be positive");
        return new DeferredCacheRead(Objects.requireNonNull(cache, "cache"), planId, id);
    }

    public CacheReadValue takeValue() {
        requireUnused();
        if (!isReady()) throw new IllegalStateException("Remote read requires a native HTTP policy");
        consumed = true;
        CacheReadValue value = ready;
        ready = null;
        return value;
    }

    public int submit(int missId, int staleId, int errorId, boolean staleHeader) {
        if (versionPlan != 0) throw new IllegalStateException("Snapshot reads also require a not-ready response policy");
        return submit(missId, missId, staleId, errorId, staleHeader);
    }

    public int submit(int missId, int notReadyId, int staleId, int errorId, boolean staleHeader) {
        requireUnused();
        if (isReady()) throw new IllegalStateException("Ready read must be consumed with takeValue");
        consumed = true;
        if (versionPlan != 0 && key == null) return cache.getDeferredVersionedJsonById(versionPlan,
                id, missId, notReadyId, staleId, errorId, staleHeader);
        if (versionPlan != 0) return cache.getDeferredVersionedJson(versionPlan, key, missId, notReadyId, staleId, errorId, staleHeader);
        return cache.getDeferredJson(key, missId, staleId, errorId, freshUntilMillis, serveStale, staleHeader);
    }

    private void requireUnused() {
        if (consumed) throw new IllegalStateException("Deferred cache reads are one-pass; prepare a new read for each response");
    }

    @Override public void close() {
        if (consumed) return;
        consumed = true;
        if (ready instanceof CacheReadSnapshot snapshot) snapshot.close();
        ready = null;
    }
}
