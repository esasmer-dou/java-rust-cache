package com.reactor.rust.cache.json;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class Utf8JsonWriterTest {
    @Test void preparedLiteralsKeepRawUtf8BytesAndAreReusableAcrossBuffers() {
        for (String text : new String[]{"", "{\"name\":", "\"\\\r\n\u0000", "\u0130stanbul \ud83d\ude80",
                "\ud800x\udc00", "\ud800\ud800", "\udc00\udc00"}) {
            var literal = Utf8JsonWriter.literal(text);
            var first = new Utf8JsonBuffer(0, 128);
            var second = new Utf8JsonBuffer(0, 128).append('[');
            assertSame(first, literal.appendTo(first));
            byte[] saved = first.toByteArray();
            assertArrayEquals(text.getBytes(StandardCharsets.UTF_8), saved);
            first.reset(1).append('x');
            if (saved.length != 0) saved[0] ^= 1;
            assertArrayEquals(("[" + text + "]").getBytes(StandardCharsets.UTF_8),
                    literal.appendTo(second).append(']').toByteArray());
            assertArrayEquals(("x" + text).getBytes(StandardCharsets.UTF_8), literal.appendTo(first).toByteArray());
        }
    }

    @Test void preparedLiteralPreservesSurrogatePairsAcrossBothBoundaries() {
        for (String text : new String[]{"", ":", "\udc00", "\ud800", "\udc00\ud800", "\udc00x\ud800",
                "\udc00\ud800\ud800", "\ud83d\ude80"}) {
            var literal = Utf8JsonWriter.literal(text);
            for (String before : new String[]{"a", "a\ud83d"}) {
                for (String after : new String[]{"b", "\ude80b"}) {
                    byte[] expected = (before + text + after).getBytes(StandardCharsets.UTF_8);
                    var out = new Utf8JsonBuffer(0, expected.length).append(before);
                    assertArrayEquals(expected, literal.appendTo(out).append(after).toByteArray());
                }
            }
        }
    }

    @Test void preparedLiteralChecksEncodedByteLimitAtPreparationAndAtAppend() {
        assertThrows(NullPointerException.class, () -> Utf8JsonWriter.literal(null));
        assertThrows(IllegalStateException.class, () -> Utf8JsonWriter.literal("x".repeat(16_385)));
        String exact = "\u011f".repeat(8192);
        assertArrayEquals(exact.getBytes(StandardCharsets.UTF_8),
                Utf8JsonWriter.literal(exact).appendTo(new Utf8JsonBuffer(0, 16_384)).toByteArray());
        assertThrows(IllegalStateException.class, () -> Utf8JsonWriter.literal(exact + "x"));
        assertThrows(IllegalStateException.class, () -> Utf8JsonWriter.literal("\udc00" + exact + "\ud800"));
        String edges = "\udc00" + "\u011f".repeat(8191) + "\ud800";
        assertArrayEquals(edges.getBytes(StandardCharsets.UTF_8),
                Utf8JsonWriter.literal(edges).appendTo(new Utf8JsonBuffer(0, 16_384)).toByteArray());

        var bounded = new Utf8JsonBuffer(0, 5).append('x').append('\ud83d');
        assertThrows(IllegalStateException.class, () -> Utf8JsonWriter.literal("abcd").appendTo(bounded));
        assertArrayEquals("x\ud83d\ude80".getBytes(StandardCharsets.UTF_8), bounded.append('\ude80').toByteArray());
        var shortPair = new Utf8JsonBuffer(0, 3).append('\ud83d');
        assertThrows(IllegalStateException.class, () -> Utf8JsonWriter.literal("\ude80").appendTo(shortPair));
    }

    static final class Prepared extends Utf8JsonWriter {
        final JsonField text;
        final JsonField number = key("n");
        Prepared(String name) { text = key(name); }
        byte[] write(String value, long n) {
            var out = json(16); text.string(out, value).append(','); number.number(out, n); return utf8(out);
        }
    }

    @Test void preparedFieldsKeepExactUtf8ForChangingValuesAndDoNotRetainDocuments() {
        var prepared = new Prepared("value");
        var expected = new Old();
        for (String value : new String[]{null, "", "İıÇçĞğÖöÜü", "🚀", "\ud800x\udc00", "\u0000\t\r\n\"\\"})
            for (long n : new long[]{0, 1, -1, Long.MIN_VALUE, Long.MAX_VALUE})
                assertArrayEquals(expected.write(value, n), prepared.write(value, n));
        byte[] first = prepared.write("unchanged", 42);
        prepared.write("other", 43);
        assertArrayEquals(expected.write("unchanged", 42), first);
    }

    @Test void preparedNamesAreEscapedOnceAndNeverBypassTheOutputByteLimit() {
        var prepared = new Prepared("İ\"\\\n🚀");
        var plain = new Utf8JsonWriter() {
            byte[] write() { var out = json(16); stringField(out, "İ\"\\\n🚀", "body").append(','); field(out, "n", 4); return utf8(out); }
        };
        assertArrayEquals(plain.write(), prepared.write("body", 4));
        var bounded = new Utf8JsonBuffer(0, 1);
        assertThrows(IllegalStateException.class, () -> prepared.text.string(bounded, "body"));
        assertEquals(0, bounded.toByteArray().length);
    }
    static class Old extends JsonWriter {
        byte[] write(String value, long n) { var out=json(16); stringField(out,"value",value).append(','); field(out,"n",n); return utf8(out); }
    }
    static class New extends Utf8JsonWriter {
        byte[] write(String value, long n) { var out=json(16); stringField(out,"value",value).append(','); field(out,"n",n); return utf8(out); }
    }
    @Test void byteExactUtf8EscapingAndPrimitiveBounds() {
        var old = new Old(); var candidate = new New();
        for (String value : new String[]{null,"", "İıÇçĞğÖöÜü", "\ud83d\ude80", "\ud800x\udc00", "\u0000\t\r\n\"\\"})
            for (long number : new long[]{0,1,-1,Long.MIN_VALUE,Long.MAX_VALUE})
                assertArrayEquals(old.write(value,number),candidate.write(value,number));
        var random = new Random(42);
        for (int i=0; i<1000; i++) {
            char[] chars = new char[64]; for(int c=0;c<chars.length;c++) chars[c]=(char)random.nextInt(65536);
            long n = random.nextLong();
            assertArrayEquals(old.write(new String(chars),n),candidate.write(new String(chars),n));
        }
    }
    @Test void limitIsBytesNotCharacters() {
        var output = new Utf8JsonBuffer(1,4);
        output.append("ğğ");
        assertEquals(4,output.toByteArray().length);
        assertThrows(IllegalStateException.class, () -> output.append('x'));
    }
    @Test void asciiRunsPreserveSurrogatesAcrossAppendBoundaries() {
        var output = new Utf8JsonBuffer(1, 1024);
        output.append("abc\ud83d").append("\ude80def").append("\ud800").append("ghi");
        output.append("\udc00jkl").append('\ud83d').append("\ude80mn");
        assertArrayEquals("abc\ud83d\ude80def?ghi?jkl\ud83d\ude80mn".getBytes(StandardCharsets.UTF_8), output.toByteArray());
        var bounded = new Utf8JsonBuffer(0, 3);
        bounded.append("abc");
        assertThrows(IllegalStateException.class, () -> bounded.append("d"));
        assertArrayEquals("abc".getBytes(StandardCharsets.UTF_8), bounded.toByteArray());
    }
    @Test void mixedAsciiUnicodeAndEveryControlCharacterMatchOriginalWriter() {
        var value = new StringBuilder("literal-prefix-İstanbul-");
        for (char c = 0; c < 32; c++) value.append(c).append("middle-ğ-");
        value.append("\"\\suffix\ud83d\ude80");
        assertArrayEquals(new Old().write(value.toString(), Long.MIN_VALUE),
                new New().write(value.toString(), Long.MIN_VALUE));
    }
    @Test void singlePassPreservesExactByteLimitsAndPendingSurrogates() {
        for (String value : new String[]{"plain-ascii", "İstanbul-🚀", "\ud800x", "\udc00"}) {
            byte[] expected = value.getBytes(StandardCharsets.UTF_8);
            assertArrayEquals(expected, new Utf8JsonBuffer(0, expected.length).append(value).toByteArray());
        }
        var full = new Utf8JsonBuffer(0, 4);
        full.append("abc").append('\ud800');
        assertArrayEquals("abc?".getBytes(StandardCharsets.UTF_8), full.toByteArray());
        assertThrows(IllegalStateException.class, () -> full.append('d'));
    }

    @Test void characterAndStringPathsMatchThroughGrowthAndSurrogateBoundaries() {
        var random = new Random(93);
        for (int sample = 0; sample < 128; sample++) {
            var text = new StringBuilder("ascii-prefix-");
            for (int i = 0; i < 128; i++) text.append((char) random.nextInt(65536));
            text.append("-suffix-\ud83d\ude80");
            String value = text.toString();
            byte[] expected = value.getBytes(StandardCharsets.UTF_8);
            var characters = new Utf8JsonBuffer(0, expected.length);
            for (int i = 0; i < value.length(); i++) characters.append(value.charAt(i));
            assertArrayEquals(expected, characters.toByteArray());
            assertArrayEquals(expected, new Utf8JsonBuffer(0, expected.length).append(value).toByteArray());
            assertThrows(IllegalStateException.class, () -> characters.append('x'));
            assertArrayEquals(expected, characters.toByteArray());
        }
    }

    @Test void quotedSinglePassMatchesEveryUtf16CodeUnitAndExactByteLimit() {
        var all = new StringBuilder(65536);
        for (int ch = 0; ch <= Character.MAX_VALUE; ch++) all.append((char) ch);
        assertArrayEquals(new Old().write(all.toString(), 42), new New().write(all.toString(), 42));
        for (String value : new String[]{null, "", "ascii", "İıÇçĞğÖöÜü", "\ud83d\ude80",
                "\ud800x\udc00", "\u0000\b\f\n\r\t\"\\"}) {
            var reference = new JsonWriter() {
                byte[] encode() { var out = json(16); quote(out, value); return utf8(out); }
            };
            byte[] expected = reference.encode();
            var exact = new Utf8JsonBuffer(0, expected.length);
            assertArrayEquals(expected, exact.appendQuoted(value).toByteArray());
            for (int limit = 1; limit < expected.length; limit++) {
                var bounded = new Utf8JsonBuffer(0, limit);
                assertThrows(IllegalStateException.class, () -> bounded.appendQuoted(value));
            }
        }
        var pending = new Utf8JsonBuffer(0, 32).append('\ud83d');
        assertArrayEquals("?\"?\"".getBytes(StandardCharsets.UTF_8),
                pending.appendQuoted("\ude80").toByteArray());
    }
}
