package com.reactor.rust.cache.internal.nativebridge;

import com.reactor.rust.cache.core.RedisCacheException;

import java.io.IOException;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Properties;

final class NativeCacheProvenance {

    private static final String MANIFEST_RESOURCE = "native/native-provenance.properties";

    private NativeCacheProvenance() {}

    static String verifyPackagedBinary(
            ClassLoader classLoader,
            String platform,
            byte[] binary,
            int expectedRedisAbi) {
        Properties manifest = loadManifest(classLoader, platform);
        return verify(manifest, platform, binary, expectedRedisAbi);
    }

    static String verifyPackagedBinary(java.net.URL binaryResource, String platform, byte[] binary, int expectedRedisAbi) {
        return verify(loadManifest(binaryResource), platform, binary, expectedRedisAbi);
    }

    static String verifyPackagedBinary(java.net.URL binaryResource, String platform, Path binary, int expectedRedisAbi)
            throws IOException {
        return verifyHash(platform, expectedHash(loadManifest(binaryResource), platform, expectedRedisAbi), sha256(binary));
    }

    private static Properties loadManifest(java.net.URL binaryResource) {
        // Resolve relative to the selected binary, not the first unrelated manifest on the classpath.
        try {
            try {
                return readManifest(new java.net.URL(binaryResource, "native-provenance.properties"));
            } catch (FileNotFoundException missingPlatformManifest) {
                return readManifest(new java.net.URL(binaryResource, "../native-provenance.properties"));
            }
        } catch (IOException error) { throw new RedisCacheException("Cannot read native provenance beside the selected binary", error); }
    }

    private static Properties readManifest(java.net.URL resource) throws IOException {
        try (InputStream input = openManifest(resource)) {
            Properties manifest = new Properties();
            manifest.load(input);
            return manifest;
        }
    }

    private static InputStream openManifest(java.net.URL resource) throws IOException {
        if ("file".equals(resource.getProtocol())) {
            try {
                return Files.newInputStream(Path.of(resource.toURI()));
            } catch (java.nio.file.NoSuchFileException missing) {
                throw new FileNotFoundException(resource.toString());
            } catch (java.net.URISyntaxException malformed) {
                throw new IOException("Invalid native manifest URI", malformed);
            }
        }
        var connection = resource.openConnection();
        connection.setUseCaches(false);
        return connection.getInputStream();
    }

    private static String verify(Properties manifest, String platform, byte[] binary, int expectedRedisAbi) {
        return verifyHash(platform, expectedHash(manifest, platform, expectedRedisAbi), sha256(binary));
    }

    private static String expectedHash(Properties manifest, String platform, int expectedRedisAbi) {
        requireEquals(manifest, "schema", "2");
        requireEquals(manifest, "redis.abi", Integer.toString(expectedRedisAbi));
        String variant = manifest.getProperty("artifact.variant", "full").trim();
        if (variant.equals("rest-redis")) {
            requireEquals(manifest, "rest.abi", "29");
            requireEquals(manifest, "dubbo.abi", "0");
            requireEquals(manifest, "glowroot.abi", "0");
            requireEquals(manifest, "features", "redis");
        } else if (!variant.equals("full")) {
            throw new RedisCacheException("Unsupported native artifact variant: " + variant);
        } else if ("0".equals(manifest.getProperty("dubbo.abi", "").trim())
                || "0".equals(manifest.getProperty("glowroot.abi", "").trim())) {
            throw new RedisCacheException("Omitted native subsystem ABIs require artifact.variant=rest-redis");
        }
        return required(manifest, platform + ".sha256");
    }

    private static String verifyHash(String platform, String expectedHash, String actualHash) {
        if (!actualHash.equalsIgnoreCase(expectedHash)) {
            throw new RedisCacheException(
                    "Packaged Redis native binary hash mismatch for " + platform
                            + ": expected " + expectedHash + " but found " + actualHash
            );
        }
        return actualHash;
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException error) {
            throw new RedisCacheException("SHA-256 digest is not available", error);
        }
    }

    static String sha256(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read > 0) {
                    digest.update(buffer, 0, read);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException error) {
            throw new RedisCacheException("SHA-256 digest is not available", error);
        }
    }

    private static Properties loadManifest(ClassLoader classLoader, String platform) {
        InputStream selected = classLoader.getResourceAsStream("native/" + platform + "/native-provenance.properties");
        if (selected == null) selected = classLoader.getResourceAsStream(MANIFEST_RESOURCE);
        try (InputStream input = selected) {
            if (input == null) {
                throw new RedisCacheException(
                        "Packaged native provenance manifest is missing: " + MANIFEST_RESOURCE
                );
            }
            Properties manifest = new Properties();
            manifest.load(input);
            return manifest;
        } catch (IOException error) {
            throw new RedisCacheException("Cannot read packaged native provenance manifest", error);
        }
    }

    private static void requireEquals(Properties properties, String key, String expected) {
        String actual = required(properties, key);
        if (!expected.equals(actual)) {
            throw new RedisCacheException(
                    "Native provenance field " + key + " must be " + expected + " but was " + actual
            );
        }
    }

    private static String required(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new RedisCacheException("Native provenance field is missing: " + key);
        }
        return value.trim();
    }
}
