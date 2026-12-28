package com.reactor.rust.cache.projection;

import com.reactor.rust.cache.api.CacheReadResult;
import com.reactor.rust.cache.api.CacheReadSnapshot;
import com.reactor.rust.cache.api.CacheReadValue;
import com.reactor.rust.cache.api.DeferredCacheRead;
import com.reactor.rust.cache.core.RustCache;
import com.reactor.rust.cache.versioned.L1VersionedJsonCacheReader;
import com.reactor.rust.cache.versioned.VersionedJsonCacheReader;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.concurrent.CompletableFuture;

/** Opt-in registry: selects Redis-only or bounded L1 once, during startup. */
public final class ConfiguredJsonProjectionReaders implements AutoCloseable {
    private interface Reader {
        CacheReadResult getById(long id);
        CacheReadResult getIndex(String name, String value);
        CacheReadResult getMeta();
        CompletableFuture<CacheReadResult> getByIdAsync(long id);
        CompletableFuture<CacheReadResult> getIndexAsync(String name, String value);
        CompletableFuture<CacheReadResult> getMetaAsync();
        default CacheReadValue readById(long id) { return getById(id); }
        default CacheReadValue readIndex(String name, String value) { return getIndex(name, value); }
        default CacheReadValue readMeta() { return getMeta(); }
        default CacheReadSnapshot snapshotById(long id) { return CacheReadSnapshot.takeOwnership(getById(id)); }
        default CacheReadSnapshot snapshotIndex(String name, String value) { return CacheReadSnapshot.takeOwnership(getIndex(name, value)); }
        default CacheReadSnapshot snapshotMeta() { return CacheReadSnapshot.takeOwnership(getMeta()); }
        default void close() {}
        default long hits() { return 0; }
        default long misses() { return 0; }
        default long slabBytes() { return 0; }
        default long activeBorrows() { return 0; }
    }

    private record Remote(VersionedJsonCacheReader reader) implements Reader {
        public CacheReadResult getById(long id) { return reader.getById(id); }
        public CacheReadResult getIndex(String name, String value) { return reader.getIndex(name, value); }
        public CacheReadResult getMeta() { return reader.getMeta(); }
        public CompletableFuture<CacheReadResult> getByIdAsync(long id) { return reader.getByIdAsync(id); }
        public CompletableFuture<CacheReadResult> getIndexAsync(String name, String value) { return reader.getIndexAsync(name, value); }
        public CompletableFuture<CacheReadResult> getMetaAsync() { return reader.getMetaAsync(); }
    }

    private record Local(L1VersionedJsonCacheReader reader) implements Reader {
        public CacheReadValue readById(long id) { return reader.snapshotById(id); }
        public CacheReadValue readIndex(String name, String value) { return reader.snapshotIndex(name, value); }
        public CacheReadValue readMeta() { return reader.snapshotMeta(); }
        public CacheReadResult getById(long id) { return reader.getById(id); }
        public CacheReadResult getIndex(String name, String value) { return reader.getIndex(name, value); }
        public CacheReadResult getMeta() { return reader.getMeta(); }
        public CompletableFuture<CacheReadResult> getByIdAsync(long id) { return reader.getByIdAsync(id); }
        public CompletableFuture<CacheReadResult> getIndexAsync(String name, String value) { return reader.getIndexAsync(name, value); }
        public CompletableFuture<CacheReadResult> getMetaAsync() { return reader.getMetaAsync(); }
        public void close() { reader.close(); }
        public long hits() { return reader.l1Hits(); }
        public long misses() { return reader.l1Misses(); }
        public long slabBytes() { return reader.options().slabBytes(); }
        public long activeBorrows() { return reader.l1ActiveBorrows(); }
        public CacheReadSnapshot snapshotById(long id) {
            return reader.snapshotById(id);
        }
        public CacheReadSnapshot snapshotIndex(String name, String value) {
            return reader.snapshotIndex(name, value);
        }
        public CacheReadSnapshot snapshotMeta() {
            return reader.snapshotMeta();
        }
    }

    private static final class MissingHolder {
        private static final Reader INSTANCE = new Reader() {
            public CacheReadResult getById(long id) { return CacheReadResult.cacheNotReady(); }
            public CacheReadResult getIndex(String name, String value) { return CacheReadResult.cacheNotReady(); }
            public CacheReadResult getMeta() { return CacheReadResult.cacheNotReady(); }
            public CompletableFuture<CacheReadResult> getByIdAsync(long id) { return CompletableFuture.completedFuture(CacheReadResult.cacheNotReady()); }
            public CompletableFuture<CacheReadResult> getIndexAsync(String name, String value) { return getByIdAsync(0); }
            public CompletableFuture<CacheReadResult> getMetaAsync() { return getByIdAsync(0); }
        };
    }

    private final Map<String, Reader> readers;

    private ConfiguredJsonProjectionReaders(Map<String, Reader> readers) {
        this.readers = Map.copyOf(readers);
    }

    public static ConfiguredJsonProjectionReaders create(RustCache cache, List<L1ProjectionSettings> settings,
                                                        long versionCacheMillis) {
        Objects.requireNonNull(cache, "cache");
        Objects.requireNonNull(settings, "settings");
        if (versionCacheMillis < 0) throw new IllegalArgumentException("versionCacheMillis must not be negative");
        Map<String, Reader> readers = new LinkedHashMap<>();
        try {
            for (L1ProjectionSettings setting : settings) {
                var base = setting.base();
                if (readers.containsKey(base.name())) throw new IllegalArgumentException("Duplicate projection name: " + base.name());
                Reader reader = setting.options() == null
                        ? new Remote(VersionedJsonCacheReader.create(cache, base.namespace(), versionCacheMillis, base.freshness()))
                        : new Local(VersionedJsonProjectionReaders.createL1Reader(cache, setting, versionCacheMillis));
                readers.put(base.name(), reader);
            }
            return new ConfiguredJsonProjectionReaders(readers);
        } catch (RuntimeException | Error failure) {
            for (Reader reader : readers.values()) reader.close();
            throw failure;
        }
    }

    public BoundProjection bind(String projection) {
        String name = requireText(projection);
        Reader found = readers.get(name);
        return new BoundProjection(found != null ? found : MissingHolder.INSTANCE);
    }

    public BoundProjection bind(Supplier<String> projection) {
        return bind(requireText(projection));
    }

    /** Metrics are assembled only when the metrics endpoint is called, not on data reads. */
    public String metricsJson(RustCache cache) {
        String nativeMetrics = cache.metricsJson();
        long hits = 0, misses = 0, slabBytes = 0, activeBorrows = 0;
        int enabled = 0;
        for (Reader reader : readers.values()) {
            hits += reader.hits(); misses += reader.misses(); slabBytes += reader.slabBytes();
            activeBorrows += reader.activeBorrows();
            if (reader instanceof Local) enabled++;
        }
        if (!nativeMetrics.endsWith("}")) throw new IllegalStateException("Invalid native cache metrics");
        return nativeMetrics.substring(0, nativeMetrics.length() - 1)
                + ",\"l1\":{\"enabled_projections\":" + enabled + ",\"hits\":" + hits
                + ",\"misses\":" + misses + ",\"slab_bytes\":" + slabBytes
                + ",\"active_borrows\":" + activeBorrows + "}}";
    }

    /** Releases L1 ownership only; the application's Redis client has its own lifecycle. */
    @Override public void close() {
        for (Reader reader : readers.values()) reader.close();
    }

    public static final class BoundProjection {
        private final Reader reader;
        private final VersionedJsonCacheReader remote;
        private BoundProjection(Reader reader) {
            this.reader = reader;
            this.remote = reader instanceof Remote selected ? selected.reader() : null;
        }
        public CacheReadResult getById(long id) {
            return remote == null ? reader.getById(id) : remote.getById(id);
        }
        public CacheReadResult getMeta() {
            return remote == null ? reader.getMeta() : remote.getMeta();
        }
        public CompletableFuture<CacheReadResult> getByIdAsync(long id) {
            return remote == null ? reader.getByIdAsync(id) : remote.getByIdAsync(id);
        }
        public CompletableFuture<CacheReadResult> getMetaAsync() {
            return remote == null ? reader.getMetaAsync() : remote.getMetaAsync();
        }
        public CacheReadValue readById(long id) {
            return remote == null ? reader.readById(id) : remote.getById(id);
        }
        public CacheReadValue readMeta() {
            return remote == null ? reader.readMeta() : remote.getMeta();
        }
        public DeferredCacheRead prepareById(long id) {
            return remote == null ? DeferredCacheRead.ready(reader.readById(id)) : remote.prepareById(id);
        }
        public DeferredCacheRead prepareMeta() {
            return remote == null ? DeferredCacheRead.ready(reader.readMeta()) : remote.prepareMeta();
        }
        public CacheReadSnapshot snapshotById(long id) { return reader.snapshotById(id); }
        public CacheReadSnapshot snapshotMeta() { return reader.snapshotMeta(); }
        public BoundIndex bind(String index) {
            return new BoundIndex(reader, remote, requireText(index));
        }

        public BoundIndex bind(Supplier<String> index) {
            return new BoundIndex(reader, remote, requireText(index));
        }
    }

    public static final class BoundIndex {
        private final Reader reader;
        private final String name;
        private final VersionedJsonCacheReader.BoundIndex index;
        private BoundIndex(Reader reader, VersionedJsonCacheReader remote, String name) {
            this.reader = reader;
            this.name = name;
            this.index = remote == null ? null : remote.bindIndex(name);
        }
        public CacheReadResult get(String value) {
            return index == null ? reader.getIndex(name, value) : index.get(value);
        }
        public CacheReadValue read(String value) {
            return index == null ? reader.readIndex(name, value) : index.get(value);
        }
        public DeferredCacheRead prepare(String value) {
            return index == null ? DeferredCacheRead.ready(reader.readIndex(name, value)) : index.prepare(value);
        }
        public CompletableFuture<CacheReadResult> getAsync(String value) {
            return index == null ? reader.getIndexAsync(name, value) : index.getAsync(value);
        }
        public CacheReadSnapshot snapshot(String value) {
            return index == null ? reader.snapshotIndex(name, value) : CacheReadSnapshot.takeOwnership(index.get(value));
        }
    }

    private static String requireText(String text) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException("Projection/index name must not be blank");
        return text;
    }

    private static String requireText(Supplier<String> value) {
        return requireText(Objects.requireNonNull(value, "name").get());
    }
}
