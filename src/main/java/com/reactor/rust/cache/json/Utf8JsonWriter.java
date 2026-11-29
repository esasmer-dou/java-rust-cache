package com.reactor.rust.cache.json;

import java.util.List;
import java.util.Objects;

/** Opt-in byte writer; the original StringBuilder JsonWriter remains source compatible. */
public abstract class Utf8JsonWriter {
    private static final int MAX_PREPARED_BYTES = 16_384;
    private final int maxBytes;
    protected Utf8JsonWriter() { this(1_048_576); }
    protected Utf8JsonWriter(int maxBytes) {
        if (maxBytes < 1) throw new IllegalArgumentException("maxBytes must be positive");
        this.maxBytes = maxBytes;
    }
    protected final Utf8JsonBuffer json(int capacity) { return new Utf8JsonBuffer(Math.min(capacity, maxBytes), maxBytes); }
    protected final byte[] utf8(Utf8JsonBuffer out) { return out.toByteArray(); }

    /** Prepare a fixed field name once, not on every row. Dynamic values remain escaped. */
    protected final JsonField key(String name) {
        var prefix = new Utf8JsonBuffer(32, MAX_PREPARED_BYTES);
        return new JsonField(quote(prefix, name).append(':').toByteArray());
    }

    /** Prepares trusted raw JSON syntax once, up to 16 KiB encoded. Not for dynamic field values. */
    protected static final JsonLiteral literal(String text) {
        Objects.requireNonNull(text, "text");
        int length = text.length();
        if (length > MAX_PREPARED_BYTES)
            throw new IllegalStateException("JSON literal exceeds " + MAX_PREPARED_BYTES + " bytes");
        char leadingLow = length > 0 && Character.isLowSurrogate(text.charAt(0)) ? text.charAt(0) : 0;
        char trailingHigh = length > 0 && Character.isHighSurrogate(text.charAt(length - 1)) ? text.charAt(length - 1) : 0;
        int start = leadingLow == 0 ? 0 : 1;
        int end = trailingHigh == 0 ? length : length - 1;
        // Each unpaired edge costs one replacement byte when the literal stands alone.
        var encoded = new Utf8JsonBuffer(32, MAX_PREPARED_BYTES - start - (length - end));
        return new JsonLiteral(encoded.appendRange(text, start, end).toByteArray(), leadingLow, trailingHigh);
    }

    protected static final class JsonLiteral {
        private final byte[] bytes;
        private final char leadingLow;
        private final char trailingHigh;

        private JsonLiteral(byte[] bytes, char leadingLow, char trailingHigh) {
            this.bytes = bytes;
            this.leadingLow = leadingLow;
            this.trailingHigh = trailingHigh;
        }

        /** Appends without quoting, preserving surrogate pairs split across adjacent writes. */
        public Utf8JsonBuffer appendTo(Utf8JsonBuffer out) {
            Objects.requireNonNull(out, "out");
            if (leadingLow != 0 || trailingHigh != 0) return appendWithSurrogateEdges(out);
            return bytes.length == 0 ? out : out.writeFieldPrefix(bytes);
        }

        private Utf8JsonBuffer appendWithSurrogateEdges(Utf8JsonBuffer out) {
            if (leadingLow != 0) out.append(leadingLow);
            if (bytes.length != 0) out.writeFieldPrefix(bytes);
            if (trailingHigh != 0) out.append(trailingHigh);
            return out;
        }
    }

    protected final class JsonField {
        private final byte[] prefix;
        private JsonField(byte[] prefix) { this.prefix = prefix; }
        public Utf8JsonBuffer number(Utf8JsonBuffer out, long value) { return out.writeFieldPrefix(prefix).append(value); }
        public Utf8JsonBuffer bool(Utf8JsonBuffer out, boolean value) { return out.writeFieldPrefix(prefix).append(value); }
        public Utf8JsonBuffer string(Utf8JsonBuffer out, String value) { return quote(out.writeFieldPrefix(prefix), value); }
        public Utf8JsonBuffer strings(Utf8JsonBuffer out, List<String> values) { return stringArray(out.writeFieldPrefix(prefix), values); }
    }
    protected final Utf8JsonBuffer field(Utf8JsonBuffer out, String name, long value) { return quote(out, name).append(':').append(value); }
    protected final Utf8JsonBuffer field(Utf8JsonBuffer out, String name, boolean value) { return quote(out, name).append(':').append(value); }
    protected final Utf8JsonBuffer stringField(Utf8JsonBuffer out, String name, String value) { return quote(quote(out, name).append(':'), value); }
    protected final Utf8JsonBuffer stringArrayField(Utf8JsonBuffer out, String name, List<String> values) { return stringArray(quote(out, name).append(':'), values); }
    protected final Utf8JsonBuffer stringArray(Utf8JsonBuffer out, List<String> values) {
        out.append('[');
        for (int i = 0; i < values.size(); i++) { if (i != 0) out.append(','); quote(out, values.get(i)); }
        return out.append(']');
    }
    protected final Utf8JsonBuffer quote(Utf8JsonBuffer out, String value) {
        return out.appendQuoted(value);
    }
}
