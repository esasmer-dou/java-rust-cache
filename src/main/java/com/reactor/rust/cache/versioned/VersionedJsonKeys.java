package com.reactor.rust.cache.versioned;

import java.nio.charset.StandardCharsets;

final class VersionedJsonKeys {

    static final long DEFAULT_VERSION_CACHE_MILLIS = 1_000L;
    static final int DEFAULT_BATCH_SIZE = 256;
    static final int MAX_BATCH_SIZE = 4_096;

    private static final int MAX_KEY_PART_BYTES = 256;
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();
    private static final long UNRESERVED_LOW = (1L << '-') | (1L << '.') | (0x3ffL << '0');
    private static final long UNRESERVED_HIGH = 0x07fffffeL | (1L << 31) | (0x07fffffeL << 32);

    private VersionedJsonKeys() {}

    static String currentKey(String namespace) {
        return namespace + ":current";
    }

    static String fenceKey(String namespace) {
        return namespace + ":fence-sequence";
    }

    static String encodeCurrentVersion(long fencingToken, String version) {
        return fencingToken + "|" + version;
    }

    static String decodeCurrentVersion(String encoded) {
        if (encoded == null) {
            return null;
        }
        int separator = encoded.indexOf('|');
        if (separator <= 0 || separator == encoded.length() - 1) {
            return encoded;
        }
        for (int i = 0; i < separator; i++) {
            if (!Character.isDigit(encoded.charAt(i))) {
                return encoded;
            }
        }
        return encoded.substring(separator + 1);
    }

    static String idKey(String namespace, String version, long id) {
        return namespace + ":v:" + version + ":id:" + id;
    }

    static String indexKey(String namespace, String version, String indexName, String indexValue) {
        return namespace + ":v:" + version + ":idx:" + sanitize(indexName) + ":" + sanitize(indexValue);
    }

    static String boundIndexSuffix(String name) {
        if (name == null || name.isEmpty() || name.length() > MAX_KEY_PART_BYTES) return null;
        for (int i = 0; i < name.length(); i++) {
            if (!isUnreserved(name.charAt(i))) return null;
        }
        return ":idx:" + name + ":";
    }

    static String metaKey(String namespace, String version) {
        return namespace + ":v:" + version + ":meta";
    }

    static String normalizeNamespace(String namespace) {
        if (namespace == null || namespace.isBlank()) {
            throw new IllegalArgumentException("namespace must not be blank");
        }
        return sanitize(namespace.trim());
    }

    static String sanitize(String value) {
        if (value != null && !value.isEmpty() && value.length() <= MAX_KEY_PART_BYTES) {
            for (int i = 0; i < value.length(); i++) {
                if (!isUnreserved(value.charAt(i))) return sanitizeSlow(value);
            }
            return value;
        }
        return sanitizeSlow(value);
    }

    private static String sanitizeSlow(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("cache key part must not be blank");
        }
        String trimmed = value.trim();
        boolean unreservedAscii = true;
        for (int i = 0; i < trimmed.length(); i++) {
            if (!isUnreserved(trimmed.charAt(i))) {
                unreservedAscii = false;
                break;
            }
        }
        if (unreservedAscii) {
            if (trimmed.length() > MAX_KEY_PART_BYTES) {
                throw new IllegalArgumentException("cache key part is too long: " + trimmed.length() + " bytes");
            }
            return trimmed;
        }
        byte[] bytes = trimmed.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_KEY_PART_BYTES) {
            throw new IllegalArgumentException("cache key part is too long: " + bytes.length + " bytes");
        }

        StringBuilder encoded = new StringBuilder(bytes.length);
        for (byte raw : bytes) {
            int valueByte = raw & 0xFF;
            if (isUnreserved(valueByte)) {
                encoded.append((char) valueByte);
            } else {
                encoded.append('%');
                encoded.append(HEX[(valueByte >>> 4) & 0x0F]);
                encoded.append(HEX[valueByte & 0x0F]);
            }
        }
        return encoded.toString();
    }

    static long requireVersionCacheMillis(long value) {
        if (value < 0) {
            throw new IllegalArgumentException("versionCacheMillis must not be negative");
        }
        return value;
    }

    static int requireBatchSize(int value) {
        if (value < 1 || value > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException("batchSize must be between 1 and " + MAX_BATCH_SIZE);
        }
        return value;
    }

    private static boolean isUnreserved(int value) {
        // Two constant ASCII bitsets keep the per-character JIT graph small; shifts use value modulo 64.
        return value >= 0 && value < 128
                && (((value < 64 ? UNRESERVED_LOW : UNRESERVED_HIGH) >>> value) & 1L) != 0;
    }
}
