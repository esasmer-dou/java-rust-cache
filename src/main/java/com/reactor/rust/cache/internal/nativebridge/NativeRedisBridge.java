package com.reactor.rust.cache.internal.nativebridge;

import com.reactor.rust.cache.config.RustCacheConfig;
import com.reactor.rust.cache.api.NativeCacheResponseHandle;
import com.reactor.rust.cache.core.RedisCacheException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.nio.ByteBuffer;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

public final class NativeRedisBridge {

    private static final String NATIVE_EXTRACT_DIR_PROPERTY = "reactor.cache.native.extract-dir";
    private static final String NATIVE_EXTRACT_DIR_ENV = "REACTOR_CACHE_NATIVE_EXTRACT_DIR";
    private static final int REDIS_TOPOLOGY_ABI_VERSION = 2;
    private static final int REDIS_SENTINEL_MASTER_CHECK_ABI_VERSION = 3;
    private static final int REDIS_FENCED_PUBLISH_ABI_VERSION = 4;
    private static final int REDIS_ASYNC_GET_ABI_VERSION = 5;
    private static final int REDIS_ACCESS_MODE_ABI_VERSION = 6;
    private static volatile PendingNativeCacheOperations pending;

    private static PendingNativeCacheOperations pendingOps() {
        PendingNativeCacheOperations current = pending;
        if (current != null) return current;
        synchronized (NativeRedisBridge.class) {
            current = pending;
            if (current == null) {
                current = new PendingNativeCacheOperations();
                pending = current;
            }
            return current;
        }
    }

    private NativeRedisBridge() {}

    static {
        loadNativeLibrary();
    }

    public static int createClient(RustCacheConfig config) {
        int abiVersion = 0;
        UnsatisfiedLinkError abiProbeFailure = null;
        try {
            abiVersion = nativeAbiVersion();
        } catch (UnsatisfiedLinkError unavailable) {
            // Pre-versioned Redis libraries may still provide the legacy constructor.
            abiProbeFailure = unavailable;
        }
        try {
            return createClient(config, abiVersion);
        } catch (UnsatisfiedLinkError failure) {
            if (abiProbeFailure != null) failure.addSuppressed(abiProbeFailure);
            throw new RedisCacheException(
                    "Cannot link native Redis client constructor; reported Redis ABI: " + describeAbi(abiVersion)
                            + ". Use rust_hyper with Redis exports and load REST/cache bridges in the same defining "
                            + "classloader. Legacy READ_WRITE requires a working legacy Redis constructor.",
                    failure);
        }
    }

    private static int createClient(RustCacheConfig config, int abiVersion) {
        int id;
        if (abiVersion >= REDIS_ACCESS_MODE_ABI_VERSION) {
            id = nativeCreateClientWithTopologyV4(
                    config.topology().wireValue(),
                    config.effectiveNodes(),
                    config.host(),
                    config.port(),
                    config.sentinelMasterName(),
                    config.sentinelUsername(),
                    config.sentinelPassword(),
                    config.username(),
                    config.password(),
                    config.database(),
                    config.connectTimeoutMs(),
                    config.readTimeoutMs(),
                    config.writeTimeoutMs(),
                    config.readConnections(),
                    config.writeConnections(),
                    config.maxReadInflight(),
                    config.maxWriteInflight(),
                    config.maxResponseBytes(),
                    config.clusterMaxRedirects(),
                    config.topologyRefreshMs(),
                    config.sentinelMasterCheckMs(),
                    config.accessMode().nativeValue());
        } else if (config.accessMode() != com.reactor.rust.cache.config.RedisAccessMode.READ_WRITE) {
            throw new RedisCacheException(
                    "Redis access-mode=" + config.accessMode().wireValue()
                            + " requires rust_hyper Redis ABI " + REDIS_ACCESS_MODE_ABI_VERSION
                            + " or newer. Loaded Redis ABI version: " + describeAbi(abiVersion));
        } else if (abiVersion >= REDIS_SENTINEL_MASTER_CHECK_ABI_VERSION) {
            id = nativeCreateClientWithTopologyV3(
                    config.topology().wireValue(),
                    config.effectiveNodes(),
                    config.host(),
                    config.port(),
                    config.sentinelMasterName(),
                    config.sentinelUsername(),
                    config.sentinelPassword(),
                    config.username(),
                    config.password(),
                    config.database(),
                    config.connectTimeoutMs(),
                    config.readTimeoutMs(),
                    config.writeTimeoutMs(),
                    config.readConnections(),
                    config.writeConnections(),
                    config.maxReadInflight(),
                    config.maxWriteInflight(),
                    config.maxResponseBytes(),
                    config.clusterMaxRedirects(),
                    config.topologyRefreshMs(),
                    config.sentinelMasterCheckMs());
        } else if (abiVersion >= REDIS_TOPOLOGY_ABI_VERSION) {
            if (config.topology() == com.reactor.rust.cache.config.RedisTopology.SENTINEL) {
                throw new RedisCacheException(
                        "Redis Sentinel topology requires rust_hyper native ABI "
                                + REDIS_SENTINEL_MASTER_CHECK_ABI_VERSION
                                + " or newer for configurable master refresh. Loaded ABI version: " + describeAbi(abiVersion));
            }
            id = nativeCreateClientWithTopology(
                    config.topology().wireValue(),
                    config.effectiveNodes(),
                    config.host(),
                    config.port(),
                    config.sentinelMasterName(),
                    config.sentinelUsername(),
                    config.sentinelPassword(),
                    config.username(),
                    config.password(),
                    config.database(),
                    config.connectTimeoutMs(),
                    config.readTimeoutMs(),
                    config.writeTimeoutMs(),
                    config.readConnections(),
                    config.writeConnections(),
                    config.maxReadInflight(),
                    config.maxWriteInflight(),
                    config.maxResponseBytes(),
                    config.clusterMaxRedirects(),
                    config.topologyRefreshMs());
        } else {
            if (config.topology() != com.reactor.rust.cache.config.RedisTopology.STANDALONE) {
                throw new RedisCacheException(
                        "Redis " + config.topology().wireValue()
                                + " topology requires rust_hyper native ABI "
                                + REDIS_TOPOLOGY_ABI_VERSION
                                + " or newer. Loaded ABI version: " + describeAbi(abiVersion));
            }
            id = nativeCreateClient(
                    config.host(),
                    config.port(),
                    config.username(),
                    config.password(),
                    config.database(),
                    config.connectTimeoutMs(),
                    config.readTimeoutMs(),
                    config.writeTimeoutMs(),
                    config.readConnections(),
                    config.writeConnections(),
                    config.maxReadInflight(),
                    config.maxWriteInflight(),
                    config.maxResponseBytes());
        }
        if (id <= 0) {
            throw new RedisCacheException("Failed to create native Redis cache client");
        }
        return id;
    }

    private static String describeAbi(int abiVersion) {
        return abiVersion == 0 ? "unknown (ABI export unavailable; legacy ABI not verified)"
                : Integer.toString(abiVersion);
    }

    private static final class CachedAbiVersion {
        static final int VALUE = probe();

        private static int probe() {
            try {
                return nativeAbiVersion();
            } catch (UnsatisfiedLinkError ignored) {
                return 0;
            }
        }
    }

    private static int nativeAbiVersionOrUnknown() {
        return CachedAbiVersion.VALUE;
    }

    public static byte[] get(int clientId, String key) {
        return nativeGet(clientId, key);
    }

    public static CompletableFuture<byte[]> getAsync(
            int clientId,
            String key,
            int timeoutMs) {
        requireAsyncAbi();
        PendingNativeCacheOperations ops = pendingOps();
        PendingNativeCacheOperations.PendingFuture<byte[]> future = ops.beginFuture(clientId);
        try {
            boolean accepted = nativeGetAsync(clientId, key, future.callbackId);
            if (accepted) {
                ops.accepted(future, timeoutMs);
            } else {
                ops.rejected(
                        future.callbackId,
                        future,
                        "Native Redis async read admission rejected the call"
                );
            }
        } catch (RuntimeException | LinkageError error) {
            ops.rejected(future.callbackId, future, error);
        }
        return future;
    }

    public static CompletableFuture<NativeCacheResponseHandle> getNativeJsonAsync(
            int clientId,
            String key,
            int timeoutMs) {
        requireAsyncAbi();
        PendingNativeCacheOperations ops = pendingOps();
        PendingNativeCacheOperations.PendingFuture<NativeCacheResponseHandle> future = ops.beginFuture(clientId);
        try {
            boolean accepted = nativeGetNativeJsonAsync(clientId, key, future.callbackId);
            if (accepted) {
                ops.accepted(future, timeoutMs);
            } else {
                ops.rejected(
                        future.callbackId,
                        future,
                        "Native Redis async read admission rejected the call"
                );
            }
        } catch (RuntimeException | LinkageError error) {
            ops.rejected(future.callbackId, future, error);
        }
        return future;
    }

    public static byte[][] mget(int clientId, String[] keys) {
        return nativeMget(clientId, keys);
    }

    public static int getDeferredJson(int clientId, String key, int miss, int stale, int error,
                                      long freshUntilMillis, boolean serveStale, boolean staleHeader) {
        if (!DeferredSupport.AVAILABLE) {
            throw new RedisCacheException("Deferred Redis HTTP reads require a native runtime with nativeSupportsDeferredJson; update the native library together with java-rust-cache");
        }
        return nativeGetDeferredJson(clientId, key, miss, stale, error, freshUntilMillis, serveStale, staleHeader);
    }

    private static final class DeferredSupport {
        private static final boolean AVAILABLE = available();
        private static boolean available() {
            try { return nativeSupportsDeferredJson(); }
            catch (UnsatisfiedLinkError unsupported) { return false; }
        }
    }

    private static native boolean nativeSupportsDeferredJson();

    public static int registerDeferredVersion(int clientId, String namespace, long cacheMillis,
                                              long maxAgeMillis, boolean serveStale) {
        try {
            return nativeRegisterDeferredVersion(clientId, namespace, cacheMillis, maxAgeMillis, serveStale);
        } catch (UnsatisfiedLinkError unsupported) {
            throw new RedisCacheException("Native snapshot reads require coordinated java-rust-cache and native library updates", unsupported);
        }
    }

    public static int getDeferredVersionedJsonById(int clientId, int planId, long id,
            int miss, int notReady, int stale, int error, boolean staleHeader) {
        return nativeGetDeferredVersionedJsonById(clientId, planId, id,
                miss, notReady, stale, error, staleHeader);
    }

    public static native void nativeInvalidateDeferredVersion(int clientId, int planId);
    public static native int nativeGetDeferredVersionedJson(int clientId, int planId, String suffix,
            int miss, int notReady, int stale, int error, boolean staleHeader);
    private static native int nativeGetDeferredVersionedJsonById(int clientId, int planId, long id,
            int miss, int notReady, int stale, int error, boolean staleHeader);
    private static native int nativeRegisterDeferredVersion(int clientId, String namespace,
            long cacheMillis, long maxAgeMillis, boolean serveStale);

    private static native int nativeGetDeferredJson(int clientId, String key, int miss, int stale, int error,
                                                    long freshUntilMillis, boolean serveStale, boolean staleHeader);

    public static boolean exists(int clientId, String key) {
        return nativeExists(clientId, key);
    }

    public static long ttl(int clientId, String key) {
        return nativeTtl(clientId, key);
    }

    public static boolean set(int clientId, String key, byte[] value, long ttlMillis) {
        return nativeSet(clientId, key, value, ttlMillis);
    }

    public static boolean setNx(int clientId, String key, byte[] value, long ttlMillis) {
        return nativeSetNx(clientId, key, value, ttlMillis);
    }

    public static int setMany(int clientId, String[] keys, byte[][] values, long ttlMillis) {
        return nativeSetMany(clientId, keys, values, ttlMillis);
    }

    public static long delete(int clientId, String key) {
        return nativeDel(clientId, key);
    }

    public static long increment(int clientId, String key, long ttlMillis) {
        return nativeIncr(clientId, key, ttlMillis);
    }

    public static boolean expire(int clientId, String key, long ttlMillis) {
        return nativeExpire(clientId, key, ttlMillis);
    }

    public static boolean acquireLock(int clientId, String key, String ownerToken, long ttlMillis) {
        return nativeAcquireLock(clientId, key, ownerToken, ttlMillis);
    }

    public static boolean supportsSnapshotBatch() {
        return SnapshotBatchSupport.AVAILABLE;
    }

    private static final class SnapshotBatchSupport {
        static final boolean AVAILABLE = probe();
        private static boolean probe() {
            try { return nativeSnapshotBatchVersion() == 1; }
            catch (UnsatisfiedLinkError legacy) { return false; }
        }
    }

    public static long beginSnapshot(int clientId, String key, String owner, String fence, long ttl) {
        return nativeBeginSnapshot(clientId, key, owner, fence, ttl);
    }

    public static boolean supportsOwnedSnapshotBatch() { return OwnedSnapshotSupport.AVAILABLE; }

    public static boolean supportsOwnedSnapshotDirect() { return OwnedSnapshotDirectSupport.AVAILABLE; }

    public static boolean supportsOwnedSnapshotPlan() { return OwnedSnapshotPlanSupport.AVAILABLE; }

    private static final class OwnedSnapshotPlanSupport {
        static final boolean AVAILABLE = probe();
        private static boolean probe() {
            try { return nativeOwnedSnapshotPlanVersion() == 1; }
            catch (UnsatisfiedLinkError legacy) { return false; }
        }
    }

    public static void putOwnedSnapshotPlan(int clientId, long batch, int kind, long id,
            String name, String value, int planId, ByteBuffer packet, int length) {
        nativeOwnedSnapshotPutPlan(clientId, batch, kind, id, name, value, planId, packet, length);
    }

    private static final class OwnedSnapshotDirectSupport {
        static final boolean AVAILABLE = probe();
        private static boolean probe() {
            try { return nativeOwnedSnapshotDirectVersion() == 1; }
            catch (UnsatisfiedLinkError legacy) { return false; }
        }
    }

    public static boolean supportsL1SlabResponse() { return L1SlabSupport.AVAILABLE; }

    private static final class L1SlabSupport {
        static final boolean AVAILABLE = available();
        private static boolean available() {
            try { return nativeL1SlabVersion() == 1; }
            catch (UnsatisfiedLinkError legacy) { return false; }
        }
    }

    public static int registerL1Slab(ByteBuffer dataSlab, ByteBuffer stateSlab, int slotCount) {
        return nativeRegisterL1Slab(dataSlab, stateSlab, slotCount);
    }

    public static void unregisterL1Slab(int slabId) {
        if (slabId > 0) {
            nativeUnregisterL1Slab(slabId);
        }
    }

    public static int borrowedL1SlotResponse(int slabId, int slot, int offset, int length) {
        return nativeBorrowedL1SlotResponse(slabId, slot, offset, length);
    }

    public static boolean supportsBorrowedSnapshotResponse() { return BorrowedSnapshotSupport.AVAILABLE; }

    private static final class BorrowedSnapshotSupport {
        static final boolean AVAILABLE = available();
        private static boolean available() {
            try { return nativeBorrowedSnapshotVersion() == 1; }
            catch (UnsatisfiedLinkError ignored) { return false; }
        }
    }

    public static int borrowedSnapshotResponse(ByteBuffer buffer, int offset, int length, Object owner) {
        return nativeBorrowedSnapshotResponse(buffer, offset, length, owner);
    }

    private static final class PinnedSnapshotSupport {
        static final boolean AVAILABLE = available();
        private static boolean available() {
            try { return nativeBorrowedPinnedSnapshotVersion() == 1; }
            catch (UnsatisfiedLinkError legacy) { return false; }
        }
    }

    public static int borrowedPinnedSnapshotResponse(ByteBuffer buffer, int offset, int length, Object owner) {
        return PinnedSnapshotSupport.AVAILABLE
                ? nativeBorrowedPinnedSnapshotResponse(buffer, offset, length, owner)
                : nativeBorrowedSnapshotResponse(buffer, offset, length, owner);
    }

    private static final class OwnedSnapshotSupport {
        static final boolean AVAILABLE = probe();
        private static boolean probe() {
            try { return nativeOwnedSnapshotVersion() == 1; }
            catch (UnsatisfiedLinkError legacy) { return false; }
        }
    }

    public static long createOwnedSnapshot(int clientId, String namespace, String version, long ttl, int count) {
        return nativeCreateOwnedSnapshot(clientId, namespace, version, ttl, count);
    }

    public static void putOwnedSnapshot(int clientId, long batch, int kind, long id, String name, String value, byte[] json) {
        nativeOwnedSnapshotPut(clientId, batch, kind, id, name, value, json);
    }

    public static void putOwnedSnapshotDirect(int clientId, long batch, int kind, long id,
            String name, String value, ByteBuffer json, int offset, int length) {
        nativeOwnedSnapshotPutDirect(clientId, batch, kind, id, name, value, json, offset, length);
    }

    public static int commitOwnedSnapshot(int clientId, long batch, String key, String owner, long fence) {
        return nativeCommitOwnedSnapshot(clientId, batch, key, owner, fence);
    }

    public static void closeOwnedSnapshot(int clientId, long batch) { nativeCloseOwnedSnapshot(clientId, batch); }

    public static int commitSnapshot(int clientId, String key, String owner, String current, long fence,
                                     String version, long ttl, String[] keys, byte[][] values) {
        return nativeCommitSnapshot(clientId, key, owner, current, fence, version, ttl, keys, values);
    }

    public static boolean renewLock(int clientId, String key, String ownerToken, long ttlMillis) {
        return nativeRenewLock(clientId, key, ownerToken, ttlMillis);
    }

    public static long startLeaseRenewal(int clientId, String key, String owner, long ttlMillis) {
        if (LeaseRenewalSupport.VERSION != 2) {
            throw new RedisCacheException("Native lease renewal requires Redis ABI-6 renewal extension version 2");
        }
        return nativeStartLeaseRenewal(clientId, key, owner, ttlMillis);
    }

    public static boolean leaseRenewalValid(long handle) { return nativeLeaseRenewalValid(handle); }

    public static boolean stopLeaseRenewal(long handle) { return nativeStopLeaseRenewal(handle); }

    public static void requireExternalLeaseControlThread() {
        if (LeaseRenewalSupport.VERSION >= 2) nativeCheckLeaseControlThread();
    }

    private static final class LeaseRenewalSupport {
        static final int VERSION = probe();
        private static int probe() {
            try { return nativeLeaseRenewalVersion(); }
            catch (UnsatisfiedLinkError legacy) { return 0; }
        }
    }

    private static native int nativeLeaseRenewalVersion();
    private static native void nativeCheckLeaseControlThread();
    private static native long nativeStartLeaseRenewal(int clientId, String key, String owner, long ttlMillis);
    private static native boolean nativeLeaseRenewalValid(long handle);
    private static native boolean nativeStopLeaseRenewal(long handle);

    public static boolean releaseLock(int clientId, String key, String ownerToken) {
        return nativeReleaseLock(clientId, key, ownerToken);
    }

    public static boolean publishFencedVersion(
            int clientId,
            String currentKey,
            long fencingToken,
            String version,
            long ttlMillis) {
        int abiVersion = nativeAbiVersionOrUnknown();
        if (abiVersion < REDIS_FENCED_PUBLISH_ABI_VERSION) {
            throw new RedisCacheException(
                    "Fenced snapshot publishing requires rust_hyper Redis ABI "
                            + REDIS_FENCED_PUBLISH_ABI_VERSION
                            + " or newer. Loaded Redis ABI version: " + describeAbi(abiVersion)
            );
        }
        return nativePublishFencedVersion(clientId, currentKey, fencingToken, version, ttlMillis);
    }

    public static void closeClient(int clientId) {
        requireExternalLeaseControlThread();
        try {
            nativeCloseClient(clientId);
        } finally {
            PendingNativeCacheOperations ops = pending;
            if (ops != null) ops.closeClient(clientId);
        }
    }

    public static void releaseResponseHandle(int nativeId) {
        if (nativeId > 0) {
            nativeReleaseResponseHandle(nativeId);
        }
    }

    public static String metricsJson() {
        return nativeMetricsJson();
    }

    public static void resetMetrics() {
        nativeResetMetrics();
    }

    private static void requireAsyncAbi() {
        int abiVersion = nativeAbiVersionOrUnknown();
        if (abiVersion < REDIS_ASYNC_GET_ABI_VERSION) {
            throw new RedisCacheException(
                    "Async Redis reads require rust_hyper Redis ABI "
                            + REDIS_ASYNC_GET_ABI_VERSION
                            + " or newer. Loaded Redis ABI version: " + describeAbi(abiVersion)
            );
        }
    }

    private static boolean completeGetAsync(
            long callbackId,
            byte[] value,
            String errorMessage) {
        PendingNativeCacheOperations ops = pending;
        return ops != null && ops.completeBytes(callbackId, value, errorMessage);
    }

    private static boolean completeNativeJsonGetAsync(
            long callbackId,
            int nativeId,
            String errorMessage) {
        PendingNativeCacheOperations ops = pending;
        return ops != null && ops.completeNativeJson(callbackId, nativeId, errorMessage);
    }

    static int pendingCountForTest() {
        PendingNativeCacheOperations ops = pending;
        return ops == null ? 0 : ops.size();
    }

    private static void loadNativeLibrary() {
        ClassLoader ownLoader = NativeRedisBridge.class.getClassLoader();
        if (loadFrameworkNativeBridge(ownLoader)) {
            return;
        }

        ClassLoader systemLoader = ClassLoader.getSystemClassLoader();
        if (systemLoader != ownLoader && loadFrameworkNativeBridge(systemLoader)) {
            return;
        }

        ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
        if (contextLoader != ownLoader
                && contextLoader != systemLoader
                && loadFrameworkNativeBridge(contextLoader)) {
            return;
        }
        UnsatisfiedLinkError resourceLoadError = loadPackagedNativeLibrary();
        if (resourceLoadError == null) {
            return;
        }

        try {
            System.loadLibrary("rust_hyper");
        } catch (UnsatisfiedLinkError e) {
            e.addSuppressed(resourceLoadError);
            throw new RedisCacheException(
                    "Failed to load native Redis cache bridge. Expected rust_hyper native library from rust-java-rest "
                            + "or java-rust-cache packaged native resources, or a platform library named rust_hyper on java.library.path="
                            + System.getProperty("java.library.path"),
                    e);
        }
    }

    private static boolean loadFrameworkNativeBridge(ClassLoader loader) {
        return NativeRedisLibraryLoader.loadFrameworkNativeBridge(NativeRedisBridge.class.getClassLoader(), loader);
    }

    private static UnsatisfiedLinkError loadPackagedNativeLibrary() {
        String resource = platformResource();
        if (resource == null) {
            return new UnsatisfiedLinkError("Unsupported platform for packaged rust_hyper native library: "
                    + System.getProperty("os.name") + "/" + System.getProperty("os.arch"));
        }

        java.net.URL binaryResource = NativeRedisBridge.class.getClassLoader().getResource(resource);
        if (binaryResource == null) {
                return new UnsatisfiedLinkError("Missing packaged native resource: " + resource);
        }
        try (InputStream input = binaryResource.openStream()) {
            Path library = NativeCacheArtifactStager.stage(
                    binaryResource,
                    platformName(resource),
                    input,
                    nativeExtractRoot(),
                    resource.substring(resource.lastIndexOf('/') + 1),
                    REDIS_ACCESS_MODE_ABI_VERSION
            );
            System.load(library.toAbsolutePath().toString());
            return null;
        } catch (UnsatisfiedLinkError e) {
            return e;
        } catch (IOException | RuntimeException e) {
            UnsatisfiedLinkError error = new UnsatisfiedLinkError("Failed to extract packaged native resource: " + resource);
            error.initCause(e);
            return error;
        }
    }

    private static Path nativeExtractRoot() {
        String configured = System.getProperty(NATIVE_EXTRACT_DIR_PROPERTY);
        if (configured == null || configured.isBlank()) {
            configured = System.getenv(NATIVE_EXTRACT_DIR_ENV);
        }
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured.trim());
        }

        String home = System.getProperty("user.home");
        if (home == null || home.isBlank()) {
            throw new RedisCacheException("user.home is not set; configure "
                    + NATIVE_EXTRACT_DIR_PROPERTY + " or " + NATIVE_EXTRACT_DIR_ENV);
        }
        return Path.of(home, ".java-rust-cache", "native");
    }

    private static String platformResource() {
        return platformResource(System.getProperty("os.name", ""), System.getProperty("os.arch", ""));
    }

    static String platformResource(String osName, String osArch) {
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        String arch = osArch == null ? "" : osArch.toLowerCase(Locale.ROOT);
        boolean x64 = arch.equals("amd64") || arch.equals("x86_64") || arch.equals("x64");
        boolean arm64 = arch.equals("aarch64") || arch.equals("arm64");
        if (os.contains("win") && x64) {
            return "native/windows-x64/rust_hyper-windows-x64.dll";
        }
        if (os.contains("linux") && x64) {
            return "native/linux-x64/librust_hyper-linux-x64.so";
        }
        if ((os.contains("mac") || os.contains("darwin")) && arm64) {
            return "native/macos-arm64/librust_hyper-macos-arm64.dylib";
        }
        if (os.contains("linux") && arm64) {
            return "native/linux-arm64/librust_hyper-linux-arm64.so";
        }
        return null;
    }

    static String platformName(String resource) {
        if (resource == null || !resource.startsWith("native/")) {
            throw new IllegalArgumentException("Invalid packaged native resource: " + resource);
        }
        int separator = resource.indexOf('/', "native/".length());
        if (separator < 0) {
            throw new IllegalArgumentException("Invalid packaged native resource: " + resource);
        }
        String platform = resource.substring("native/".length(), separator);
        return switch (platform) {
            case "windows-x64", "linux-x64", "macos-arm64", "linux-arm64" -> platform;
            default -> throw new IllegalArgumentException("Unsupported packaged native platform: " + platform);
        };
    }

    private static native int nativeCreateClient(
            String host,
            int port,
            String username,
            String password,
            int database,
            int connectTimeoutMs,
            int readTimeoutMs,
            int writeTimeoutMs,
            int readConnections,
            int writeConnections,
            int maxReadInflight,
            int maxWriteInflight,
            int maxResponseBytes);

    private static native int nativeAbiVersion();

    private static native int nativeCreateClientWithTopology(
            String topology,
            String nodes,
            String host,
            int port,
            String sentinelMasterName,
            String sentinelUsername,
            String sentinelPassword,
            String username,
            String password,
            int database,
            int connectTimeoutMs,
            int readTimeoutMs,
            int writeTimeoutMs,
            int readConnections,
            int writeConnections,
            int maxReadInflight,
            int maxWriteInflight,
            int maxResponseBytes,
            int clusterMaxRedirects,
            int topologyRefreshMs);

    private static native int nativeCreateClientWithTopologyV3(
            String topology,
            String nodes,
            String host,
            int port,
            String sentinelMasterName,
            String sentinelUsername,
            String sentinelPassword,
            String username,
            String password,
            int database,
            int connectTimeoutMs,
            int readTimeoutMs,
            int writeTimeoutMs,
            int readConnections,
            int writeConnections,
            int maxReadInflight,
            int maxWriteInflight,
            int maxResponseBytes,
            int clusterMaxRedirects,
            int topologyRefreshMs,
            int sentinelMasterCheckMs);

    private static native int nativeCreateClientWithTopologyV4(
            String topology,
            String nodes,
            String host,
            int port,
            String sentinelMasterName,
            String sentinelUsername,
            String sentinelPassword,
            String username,
            String password,
            int database,
            int connectTimeoutMs,
            int readTimeoutMs,
            int writeTimeoutMs,
            int readConnections,
            int writeConnections,
            int maxReadInflight,
            int maxWriteInflight,
            int maxResponseBytes,
            int clusterMaxRedirects,
            int topologyRefreshMs,
            int sentinelMasterCheckMs,
            int accessMode);

    private static native byte[] nativeGet(int clientId, String key);

    private static native boolean nativeGetAsync(int clientId, String key, long callbackId);

    private static native boolean nativeGetNativeJsonAsync(int clientId, String key, long callbackId);

    private static native void nativeReleaseResponseHandle(int nativeId);

    private static native byte[][] nativeMget(int clientId, String[] keys);

    private static native boolean nativeExists(int clientId, String key);

    private static native long nativeTtl(int clientId, String key);

    private static native boolean nativeSet(int clientId, String key, byte[] value, long ttlMillis);

    private static native boolean nativeSetNx(int clientId, String key, byte[] value, long ttlMillis);

    private static native int nativeSetMany(int clientId, String[] keys, byte[][] values, long ttlMillis);

    private static native long nativeDel(int clientId, String key);

    private static native long nativeIncr(int clientId, String key, long ttlMillis);

    private static native boolean nativeExpire(int clientId, String key, long ttlMillis);

    private static native boolean nativeAcquireLock(int clientId, String key, String ownerToken, long ttlMillis);

    private static native int nativeSnapshotBatchVersion();
    private static native int nativeOwnedSnapshotVersion();
    private static native int nativeOwnedSnapshotDirectVersion();
    private static native int nativeOwnedSnapshotPlanVersion();
    private static native void nativeOwnedSnapshotPutPlan(int clientId, long batch, int kind, long id,
            String name, String value, int planId, ByteBuffer packet, int length);
    private static native int nativeL1SlabVersion();
    private static native int nativeRegisterL1Slab(ByteBuffer dataSlab, ByteBuffer stateSlab, int slotCount);
    private static native void nativeUnregisterL1Slab(int slabId);
    private static native int nativeBorrowedL1SlotResponse(int slabId, int slot, int offset, int length);
    private static native int nativeBorrowedSnapshotVersion();
    private static native int nativeBorrowedSnapshotResponse(ByteBuffer buffer, int offset, int length, Object owner);
    private static native int nativeBorrowedPinnedSnapshotVersion();
    private static native int nativeBorrowedPinnedSnapshotResponse(ByteBuffer buffer, int offset, int length, Object owner);
    private static native long nativeCreateOwnedSnapshot(int clientId, String namespace, String version, long ttl, int count);
    private static native void nativeOwnedSnapshotPut(int clientId, long batch, int kind, long id,
            String name, String value, byte[] json);
    private static native void nativeOwnedSnapshotPutDirect(int clientId, long batch, int kind, long id,
            String name, String value, ByteBuffer json, int offset, int length);
    private static native int nativeCommitOwnedSnapshot(int clientId, long batch, String key, String owner, long fence);
    private static native void nativeCloseOwnedSnapshot(int clientId, long batch);
    private static native long nativeBeginSnapshot(int clientId, String key, String owner, String fence, long ttl);
    private static native int nativeCommitSnapshot(int clientId, String key, String owner, String current,
            long fence, String version, long ttl, String[] keys, byte[][] values);

    private static native boolean nativeRenewLock(int clientId, String key, String ownerToken, long ttlMillis);

    private static native boolean nativeReleaseLock(int clientId, String key, String ownerToken);

    private static native boolean nativePublishFencedVersion(
            int clientId,
            String currentKey,
            long fencingToken,
            String version,
            long ttlMillis);

    private static native void nativeCloseClient(int clientId);

    private static native String nativeMetricsJson();

    private static native void nativeResetMetrics();
}
