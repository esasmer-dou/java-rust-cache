package com.reactor.rust.cache.internal.nativebridge;

import com.reactor.rust.cache.core.RedisCacheException;

import java.io.IOException;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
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
        PureSha256 digest = new PureSha256();
        digest.update(bytes, 0, bytes.length);
        return digest.digestHex();
    }

    static String sha256(Path path) throws IOException {
        PureSha256 digest = new PureSha256();
        try (InputStream input = Files.newInputStream(path)) {
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read > 0) {
                    digest.update(buffer, 0, read);
                }
            }
        }
        return digest.digestHex();
    }

    /**
     * Minimal RFC 6234 / FIPS 180-4 SHA-256 for startup native provenance verification.
     * Avoids initializing {@code java.security.MessageDigest} / JCE providers on OpenJ9.
     */
    private static final class PureSha256 {
        private static final int[] K = {
                0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
                0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
                0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
                0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
                0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
                0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
                0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
                0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
        };
        private static final char[] HEX = "0123456789abcdef".toCharArray();

        private final int[] state = {
                0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a,
                0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19
        };
        private final byte[] block = new byte[64];
        private final int[] w = new int[64];
        private int blockPos;
        private long totalBytes;

        void update(byte[] input, int offset, int length) {
            totalBytes += length;
            int pos = offset;
            int end = offset + length;
            if (blockPos > 0) {
                int take = Math.min(64 - blockPos, end - pos);
                System.arraycopy(input, pos, block, blockPos, take);
                blockPos += take;
                pos += take;
                if (blockPos == 64) {
                    compress(block, 0);
                    blockPos = 0;
                }
            }
            while (end - pos >= 64) {
                compress(input, pos);
                pos += 64;
            }
            if (pos < end) {
                int rem = end - pos;
                System.arraycopy(input, pos, block, 0, rem);
                blockPos = rem;
            }
        }

        String digestHex() {
            long bitLength = totalBytes << 3;
            block[blockPos++] = (byte) 0x80;
            if (blockPos > 56) {
                while (blockPos < 64) block[blockPos++] = 0;
                compress(block, 0);
                blockPos = 0;
            }
            while (blockPos < 56) block[blockPos++] = 0;
            for (int shift = 56; shift >= 0; shift -= 8) {
                block[blockPos++] = (byte) (bitLength >>> shift);
            }
            compress(block, 0);
            char[] hex = new char[64];
            for (int i = 0; i < 8; i++) {
                int v = state[i];
                int base = i << 3;
                hex[base] = HEX[(v >>> 28) & 0xF];
                hex[base + 1] = HEX[(v >>> 24) & 0xF];
                hex[base + 2] = HEX[(v >>> 20) & 0xF];
                hex[base + 3] = HEX[(v >>> 16) & 0xF];
                hex[base + 4] = HEX[(v >>> 12) & 0xF];
                hex[base + 5] = HEX[(v >>> 8) & 0xF];
                hex[base + 6] = HEX[(v >>> 4) & 0xF];
                hex[base + 7] = HEX[v & 0xF];
            }
            return new String(hex);
        }

        private void compress(byte[] buf, int off) {
            int[] w = this.w;
            for (int i = 0; i < 16; i++) {
                int j = off + (i << 2);
                w[i] = ((buf[j] & 0xFF) << 24)
                        | ((buf[j + 1] & 0xFF) << 16)
                        | ((buf[j + 2] & 0xFF) << 8)
                        | (buf[j + 3] & 0xFF);
            }
            for (int i = 16; i < 64; i++) {
                int v0 = w[i - 15];
                int s0 = Integer.rotateRight(v0, 7) ^ Integer.rotateRight(v0, 18) ^ (v0 >>> 3);
                int v1 = w[i - 2];
                int s1 = Integer.rotateRight(v1, 17) ^ Integer.rotateRight(v1, 19) ^ (v1 >>> 10);
                w[i] = w[i - 16] + s0 + w[i - 7] + s1;
            }
            int a = state[0], b = state[1], c = state[2], d = state[3];
            int e = state[4], f = state[5], g = state[6], h = state[7];
            for (int i = 0; i < 64; i++) {
                int s1 = Integer.rotateRight(e, 6) ^ Integer.rotateRight(e, 11) ^ Integer.rotateRight(e, 25);
                int ch = (e & f) ^ (~e & g);
                int temp1 = h + s1 + ch + K[i] + w[i];
                int s0 = Integer.rotateRight(a, 2) ^ Integer.rotateRight(a, 13) ^ Integer.rotateRight(a, 22);
                int maj = (a & b) ^ (a & c) ^ (b & c);
                int temp2 = s0 + maj;
                h = g; g = f; f = e; e = d + temp1;
                d = c; c = b; b = a; a = temp1 + temp2;
            }
            state[0] += a; state[1] += b; state[2] += c; state[3] += d;
            state[4] += e; state[5] += f; state[6] += g; state[7] += h;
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
