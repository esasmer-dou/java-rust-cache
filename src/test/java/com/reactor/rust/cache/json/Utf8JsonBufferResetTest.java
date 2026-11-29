package com.reactor.rust.cache.json;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class Utf8JsonBufferResetTest {
    @Test void finalCountCopyMatchesPatchAcrossDigitsOffsetsAndUnicode() {
        for (String prefix : new String[]{"", "[", "\u0130\u011f\ud800x:"}) {
            for (String suffix : new String[]{"", "]", ":\u00e7\ud83d\ude80\udc00!"}) {
                var out = new Utf8JsonBuffer(0, 128).append(prefix);
                int offset = out.reserveNonNegativeInt();
                out.append(suffix);
                byte[] original = out.toByteArray();
                for (int value : new int[]{0, 9, 10, 99, 100, 999, 1000, Integer.MAX_VALUE}) {
                    var legacy = new Utf8JsonBuffer(0, 128).append(prefix);
                    int oldOffset = legacy.reserveNonNegativeInt();
                    byte[] expected = legacy.append(suffix).patchNonNegativeInt(oldOffset, value).toByteArray();
                    byte[] result = out.toByteArrayWithNonNegativeInt(offset, value);
                    assertArrayEquals(expected, result);
                    assertArrayEquals((prefix + value + suffix).getBytes(StandardCharsets.UTF_8), result);
                    result[0] ^= 1;
                    assertArrayEquals(original, out.toByteArray());
                    assertArrayEquals(expected, out.toByteArrayWithNonNegativeInt(offset, value));
                }
            }
        }
    }

    @Test void finalCountCopyRejectsInvalidOrStaleOffsetAndPreservesPendingSurrogate() {
        var out = new Utf8JsonBuffer(0, 64);
        assertThrows(IllegalArgumentException.class, () -> out.toByteArrayWithNonNegativeInt(0, 0));
        out.append('[');
        int offset = out.reserveNonNegativeInt();
        for (int bad : new int[]{Integer.MIN_VALUE, -1, 0, offset + 1, Integer.MAX_VALUE})
            assertThrows(IllegalArgumentException.class, () -> out.toByteArrayWithNonNegativeInt(bad, 42));
        assertThrows(IllegalArgumentException.class, () -> out.toByteArrayWithNonNegativeInt(offset, -1));
        out.append('\ud83d');
        assertThrows(IllegalArgumentException.class, () -> out.toByteArrayWithNonNegativeInt(offset, 42));
        out.append('\ude80').append(']');
        byte[] saved = out.toByteArrayWithNonNegativeInt(offset, 42);
        assertArrayEquals("[0\ud83d\ude80]".getBytes(StandardCharsets.UTF_8), out.toByteArray());
        out.reset(1).append('x');
        assertThrows(IllegalArgumentException.class, () -> out.toByteArrayWithNonNegativeInt(offset, 42));
        assertArrayEquals("[42\ud83d\ude80]".getBytes(StandardCharsets.UTF_8), saved);
    }

    @Test void finalCountCopyHonorsExactLimitWithoutConsumingScratchSpace() {
        for (int limit : new int[]{10, 1_048_576}) {
            var out = new Utf8JsonBuffer(0, limit);
            int offset = out.reserveNonNegativeInt();
            out.append("x".repeat(limit - 10));
            byte[] exact = out.toByteArrayWithNonNegativeInt(offset, Integer.MAX_VALUE);
            assertEquals(limit, exact.length);
            assertEquals("2147483647", new String(exact, 0, 10, StandardCharsets.US_ASCII));
            out.append('!');
            byte[] original = out.toByteArray();
            assertThrows(IllegalStateException.class, () -> out.toByteArrayWithNonNegativeInt(offset, Integer.MAX_VALUE));
            assertArrayEquals(original, out.toByteArray());
            assertArrayEquals(original, out.toByteArrayWithNonNegativeInt(offset, 0));
            assertEquals(limit == 10 ? '7' : 'x', (char) exact[limit - 1]);
        }
    }

    @Test void countPatchPreservesUtf8SuffixAcrossDecimalAndCapacityBoundaries() {
        for (int value : new int[]{0, 1, 9, 10, 99, 100, 999, 1000, Integer.MAX_VALUE}) {
            String expected = "{\"size\":" + value + ",\"name\":\"Çağrı 🚀\"}";
            int length = expected.getBytes(StandardCharsets.UTF_8).length;
            var out = new Utf8JsonBuffer(0, length).append("{\"size\":");
            int count = out.reserveNonNegativeInt();
            out.append(",\"name\":\"Çağrı 🚀\"}").patchNonNegativeInt(count, value);
            assertArrayEquals(expected.getBytes(StandardCharsets.UTF_8), out.toByteArray());
            out.reset(1).append('[');
            int next = out.reserveNonNegativeInt();
            out.append(']').patchNonNegativeInt(next, 7);
            assertArrayEquals("[7]".getBytes(StandardCharsets.UTF_8), out.toByteArray());
        }
    }

    @Test void invalidOrOversizedCountPatchDoesNotMutateDocument() {
        var out = new Utf8JsonBuffer(0, 6).append('[');
        int count = out.reserveNonNegativeInt();
        out.append(",12]");
        byte[] original = out.toByteArray();
        assertThrows(IllegalStateException.class, () -> out.patchNonNegativeInt(count, 10));
        assertThrows(IllegalArgumentException.class, () -> out.patchNonNegativeInt(-1, 1));
        assertThrows(IllegalArgumentException.class, () -> out.patchNonNegativeInt(6, 1));
        assertThrows(IllegalArgumentException.class, () -> out.patchNonNegativeInt(0, 1));
        assertThrows(IllegalArgumentException.class, () -> out.patchNonNegativeInt(count, -1));
        assertArrayEquals(original, out.toByteArray());
        var pending = new Utf8JsonBuffer(0, 32);
        int offset = pending.reserveNonNegativeInt();
        pending.append('\ud800');
        assertThrows(IllegalArgumentException.class, () -> pending.patchNonNegativeInt(offset, 1));
        assertArrayEquals("0?".getBytes(StandardCharsets.UTF_8), pending.toByteArray());
    }

    @Test void previousOutputAndSurrogateStateDoNotEscapeIntoNextDocument() {
        var out = new Utf8JsonBuffer(32, 4096).append("İstanbul 🚀");
        byte[] first = out.toByteArray();
        out.append('\ud800').reset(32).append("next");
        assertArrayEquals("İstanbul 🚀".getBytes(StandardCharsets.UTF_8), first);
        assertArrayEquals("next".getBytes(StandardCharsets.UTF_8), out.toByteArray());
    }

    @Test void oversizedScratchIsDiscardedWithoutChangingLimits() {
        var out = new Utf8JsonBuffer(32, 4096).append("x".repeat(3000));
        out.reset(32).append("small");
        assertArrayEquals("small".getBytes(StandardCharsets.UTF_8), out.toByteArray());
        assertThrows(IllegalStateException.class, () -> out.append("x".repeat(4096)));
        out.reset(32).append("again");
        assertArrayEquals("again".getBytes(StandardCharsets.UTF_8), out.toByteArray());
    }

    @Test void invalidResetDoesNotMutateTheCurrentDocument() {
        var out = new Utf8JsonBuffer(32, 64).append("kept");
        assertThrows(IllegalArgumentException.class, () -> out.reset(0));
        assertThrows(IllegalArgumentException.class, () -> out.reset(65));
        assertArrayEquals("kept".getBytes(StandardCharsets.UTF_8), out.toByteArray());
    }
}
