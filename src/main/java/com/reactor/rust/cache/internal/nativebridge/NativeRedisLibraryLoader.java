package com.reactor.rust.cache.internal.nativebridge;

import com.reactor.rust.cache.core.RedisCacheException;

final class NativeRedisLibraryLoader {

    private static final String REST_BRIDGE = "com.reactor.rust.bridge.NativeBridge";

    private NativeRedisLibraryLoader() {}

    static boolean loadFrameworkNativeBridge(ClassLoader owner, ClassLoader lookup) {
        if (lookup == null) return false;
        try {
            Class<?> bridge = Class.forName(REST_BRIDGE, false, lookup);
            if (bridge.getClassLoader() != owner) {
                throw new RedisCacheException(
                        "Cannot share rust_hyper across different defining classloaders: REST NativeBridge owner="
                                + bridge.getClassLoader() + ", Redis bridge owner=" + owner
                                + ". Load both bridges in the same defining classloader; "
                                + "Rejected before initializing REST or loading another native library.");
            }
            Class.forName(REST_BRIDGE, true, lookup);
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        } catch (LinkageError error) {
            throw new RedisCacheException(
                    "rust-java-rest NativeBridge was found but failed to initialize. "
                            + "Use a rust-java-rest/native binary version that exports java-rust-cache JNI symbols.",
                    error);
        }
    }
}
