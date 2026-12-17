package com.reactor.rust.cache.versioned;

import com.reactor.rust.cache.api.CacheReadLease;
import com.reactor.rust.cache.api.CacheReadResult;
import com.reactor.rust.cache.api.CacheReadSnapshot;
import com.reactor.rust.cache.internal.nativebridge.NativeRedisBridge;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;

/** Fixed two-way off-heap storage. Wait-free reader pins exclude writers; no TLS, locks, native calls or raw buffer escape. */
public final class VersionedL1Cache implements AutoCloseable {
    // High bit marks an exclusive writer; readers use wait-free getAndAdd and unwind on < 0.
    private static final long WRITING = Long.MIN_VALUE;
    private static final long EXHAUSTED = Long.MAX_VALUE;
    // Pad each slot state and hit stripe to its own 64-byte cache line (64 bytes / 8 longs).
    private static final int LINE_SHIFT = 3;
    private static final int STATE_BYTE_SHIFT = 6; // 64 bytes per slot state
    private static final int HIT_STRIPE_COUNT = 8;
    private static final int HIT_STRIPE_MASK = HIT_STRIPE_COUNT - 1;
    private static final int ASCII_KEY_FLAG = 1 << 30;
    private static final int KEY_LEN_MASK = ASCII_KEY_FLAG - 1;
    private static final boolean NATIVE_LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static final VarHandle STATE_VIEW =
            MethodHandles.byteBufferViewVarHandle(long[].class, ByteOrder.nativeOrder());

    /** maxBytes includes the direct slab and a conservative fixed Java metadata allowance. */
    public record Options(int maxEntries, int maxEntryBytes, int maxKeyChars, long maxAgeMillis, long maxBytes) {
        public Options {
            if (maxEntries < 2 || maxEntries > 65536 || Integer.bitCount(maxEntries) != 1
                    || maxEntryBytes < 1 || maxEntryBytes > 262144 || maxKeyChars < 1 || maxKeyChars > 4096
                    || maxAgeMillis < 0 || maxBytes < 1 || maxBytes > 64L * 1024 * 1024) {
                throw new IllegalArgumentException("L1 needs bounded power-of-two entries, payload, keys, age and <=64MiB total budget");
            }
            long slab = (long) maxEntries * (maxEntryBytes + 2L * maxKeyChars);
            long total = slab + metadataBytes(maxEntries);
            if (slab > Integer.MAX_VALUE || total > maxBytes) {
                throw new IllegalArgumentException("L1 slab plus metadata exceeds maxBytes: " + total);
            }
        }
        public static Options defaults() { return new Options(64, 8192, 256, 1000, 1024 * 1024); }
        public long slabBytes() { return (long) maxEntries * (maxEntryBytes + 2L * maxKeyChars); }
        public long totalBytesEstimate() { return slabBytes() + metadataBytes(maxEntries); }
        private static long metadataBytes(int entries) { return 8192L + 96L * entries; }
    }

    /** Cache-line padded AtomicLong to eliminate false sharing without Striped64/LongAdder JIT IR bloat. */
    private static final class PaddedAtomicLong extends AtomicLong {
        @SuppressWarnings("unused")
        private long p1, p2, p3, p4, p5, p6, p7;

        PaddedAtomicLong() { super(); }
        PaddedAtomicLong(long initialValue) { super(initialValue); }
    }

    private final Options options;
    private final int setMask;
    private final int slotStride;
    private final int keyBytes;
    private final int maxEntryBytes;
    private final int maxKeyChars;
    private final long maxAgeMillis;
    private final int slotCount;
    private final ByteBuffer stateSlab;
    private final long[] epochs, keys, inserted;
    private final int[] lengths, keyLengths;
    private final boolean[] stale;
    private final PaddedAtomicLong epoch;
    private final PaddedAtomicLong replacement = new PaddedAtomicLong();
    private final AtomicLongArray hitStripes = new AtomicLongArray(HIT_STRIPE_COUNT << LINE_SHIFT);
    private final PaddedAtomicLong misses = new PaddedAtomicLong();
    private volatile ByteBuffer slab;
    private volatile int nativeSlabId; // 0 = unregistered, -1 = unsupported/closed, > 0 = registered native slab id

    public VersionedL1Cache(Options options) { this(options, 1); }

    VersionedL1Cache(Options options, long initialEpoch) {
        this.options = Objects.requireNonNull(options, "options");
        if (initialEpoch < 1) throw new IllegalArgumentException("Invalid epoch");
        int count = options.maxEntries();
        this.slotCount = count;
        this.maxEntryBytes = options.maxEntryBytes();
        this.maxKeyChars = options.maxKeyChars();
        this.maxAgeMillis = options.maxAgeMillis();
        this.setMask = (count >>> 1) - 1;
        this.keyBytes = maxKeyChars << 1;
        this.slotStride = maxEntryBytes + keyBytes;
        stateSlab = ByteBuffer.allocateDirect(count << STATE_BYTE_SHIFT).order(ByteOrder.nativeOrder());
        epochs = new long[count]; keys = new long[count]; inserted = new long[count];
        lengths = new int[count]; keyLengths = new int[count];
        stale = new boolean[count];
        epoch = new PaddedAtomicLong(initialEpoch);
        slab = ByteBuffer.allocateDirect(Math.toIntExact(options.slabBytes())).order(ByteOrder.nativeOrder());
    }

    // Exact return-type VarHandle calls are required for OpenJ9 21 direct ByteBuffer intrinsics.
    private long getState(int slot) {
        return (long) STATE_VIEW.getVolatile(stateSlab, slot << STATE_BYTE_SHIFT);
    }

    private long addState(int slot, long delta) {
        return (long) STATE_VIEW.getAndAdd(stateSlab, slot << STATE_BYTE_SHIFT, delta);
    }

    private boolean casState(int slot, long expected, long update) {
        return STATE_VIEW.compareAndSet(stateSlab, slot << STATE_BYTE_SHIFT, expected, update);
    }

    private int ensureNativeSlabId(ByteBuffer memory) {
        int id = nativeSlabId;
        if (id != 0) return id > 0 ? id : 0;
        synchronized (this) {
            id = nativeSlabId;
            if (id != 0) return id > 0 ? id : 0;
            if (slab != memory || !NativeRedisBridge.supportsL1SlabResponse()) {
                nativeSlabId = -1;
                return 0;
            }
            try {
                int registered = NativeRedisBridge.registerL1Slab(memory, stateSlab, slotCount);
                nativeSlabId = registered > 0 ? registered : -1;
                return registered > 0 ? registered : 0;
            } catch (RuntimeException | LinkageError ignored) {
                nativeSlabId = -1;
                return 0;
            }
        }
    }

    private void recordHit() {
        hitStripes.getAndIncrement((((int) Thread.currentThread().threadId()) & HIT_STRIPE_MASK) << LINE_SHIFT);
    }

    public Options options() { return options; }
    public long epoch() { return epoch.get(); }
    public long hitCount() {
        long total = 0;
        for (int i = 0; i < HIT_STRIPE_COUNT; i++) {
            total += hitStripes.get(i << LINE_SHIFT);
        }
        return total;
    }
    public long missCount() { return misses.get(); }
    /** Diagnostic-only bounded scan; no extra counters are updated on the read path. */
    public long activeBorrows() {
        long total = 0;
        for (int i = 0; i < slotCount; i++) {
            long pins = getState(i);
            if (pins > 0) total += pins;
        }
        return total;
    }
    public boolean isClosed() { return slab == null; }
    public Lease newLease() { return new Lease(); }

    /** O(1): no array walk or payload clearing. Exhaustion never recycles an epoch. */
    public long invalidate() {
        for (;;) {
            long old = epoch.get();
            if (old == EXHAUSTED) return old;
            if (epoch.compareAndSet(old, old + 1)) return old + 1;
        }
    }

    /** A published pointer generation can advance storage, never roll it back. */
    void advanceEpoch(long minimum) {
        for (;;) {
            long old = epoch.get();
            if (old >= minimum || epoch.compareAndSet(old, minimum)) return;
        }
    }

    public boolean borrow(long key, long expectedEpoch, long nowMillis, String version,
                          CacheReadResult.Status status, Lease target) {
        return borrow(key, null, null, expectedEpoch, nowMillis, version, status, target);
    }

    public boolean borrow(String key, long expectedEpoch, long nowMillis, String version,
                          CacheReadResult.Status status, Lease target) {
        checkKey(key);
        return borrow(key.hashCode(), key, null, expectedEpoch, nowMillis, version, status, target);
    }

    boolean borrow(long key, String text, String tail, long expectedEpoch, long now, String version,
                   CacheReadResult.Status status, Lease target) {
        target.requireDetached();
        ByteBuffer memory = slab;
        int slot = pinSlot(memory, key, text, tail, expectedEpoch, now);
        if (slot < 0) return false;
        target.pin(this, memory, slot, payloadOffset(slot), lengths[slot], version,
                stale[slot] ? CacheReadResult.Status.STALE_HIT : status);
        return true;
    }

    CacheReadResult copy(long key, String text, String tail, long expectedEpoch, long now,
                         CacheReadResult.Status status) {
        ByteBuffer memory = slab;
        int slot = pinSlot(memory, key, text, tail, expectedEpoch, now);
        if (slot < 0) return null;
        try {
            byte[] bytes = new byte[lengths[slot]];
            memory.get(payloadOffset(slot), bytes, 0, bytes.length);
            return stale[slot] || status == CacheReadResult.Status.STALE_HIT
                    ? CacheReadResult.staleHit(bytes) : CacheReadResult.hit(bytes);
        } finally { addState(slot, -1L); }
    }

    CacheReadSnapshot snapshot(long key, String text, String tail, long expectedEpoch, long now,
                               String version, CacheReadResult.Status status) {
        ByteBuffer memory = slab;
        int slot = pinSlot(memory, key, text, tail, expectedEpoch, now);
        if (slot < 0) return null;
        try {
            return new Snapshot(this, memory, slot, payloadOffset(slot), lengths[slot], version,
                    stale[slot] ? CacheReadResult.Status.STALE_HIT : status);
        } catch (RuntimeException | Error failure) {
            addState(slot, -1L);
            throw failure;
        }
    }

    private int pinSlot(ByteBuffer memory, long key, String text, String tail, long expectedEpoch, long now) {
        if (memory == null) throw new IllegalStateException("L1 is closed");
        if (expectedEpoch == EXHAUSTED) { misses.incrementAndGet(); return -1; }
        int keyLen = keyLength(text, tail);
        int first = set(key);
        for (int slot = first; slot < first + 2; slot++) {
            long state = getState(slot);
            if (state < 0 || state >= Integer.MAX_VALUE) continue;
            // Speculative lock-free pre-check after acquire read of slot state:
            // avoids wasted atomic op on empty slots, 2nd-way hits, and misses.
            int storedLen = keyLengths[slot];
            int rawLen = storedLen < 0 ? storedLen : (storedLen & KEY_LEN_MASK);
            if (epochs[slot] != expectedEpoch || keys[slot] != key || rawLen != keyLen) continue;
            long prev = addState(slot, 1L);
            if (prev < 0 || prev >= Integer.MAX_VALUE) {
                addState(slot, -1L);
                continue;
            }
            boolean keep = false;
            try {
                if (slab == null) throw new IllegalStateException("L1 is closed");
                long ins = inserted[slot];
                if (epoch.get() != expectedEpoch || epochs[slot] != expectedEpoch || keys[slot] != key
                        || !sameKey(memory, slot, text, tail, keyLen) || now < ins
                        || (maxAgeMillis != 0 && (now - ins < 0 || now - ins >= maxAgeMillis))) continue;
                keep = true;
                recordHit();
                return slot;
            } finally { if (!keep) addState(slot, -1L); }
        }
        misses.incrementAndGet();
        return -1;
    }

    boolean storeAndBorrow(long key, String text, long expectedEpoch, long now, byte[] value,
                           String version, CacheReadResult.Status status, Lease target) {
        return storeAndBorrow(key, text, null, expectedEpoch, now, value, version, status, target);
    }

    boolean storeAndBorrow(long key, String text, String tail, long expectedEpoch, long now, byte[] value,
                           String version, CacheReadResult.Status status, Lease target) {
        if (target != null) target.requireDetached();
        ByteBuffer memory = slab;
        return store(key, text, tail, expectedEpoch, now, value, version, status, target, memory, false) >= 0;
    }

    /** Transfers the insertion pin directly to the response, including the first cache fill. */
    CacheReadSnapshot storeAndSnapshot(long key, String text, String tail, long expectedEpoch, long now,
                                      byte[] value, String version, CacheReadResult.Status status) {
        ByteBuffer memory = slab;
        int slot = store(key, text, tail, expectedEpoch, now, value, version, status, null, memory, true);
        if (slot < 0) return null;
        try {
            return new Snapshot(this, memory, slot, payloadOffset(slot), value.length, version, status);
        } catch (RuntimeException | Error failure) {
            addState(slot, -1L);
            throw failure;
        }
    }

    private int store(long key, String text, String tail, long expectedEpoch, long now, byte[] value,
                      String version, CacheReadResult.Status status, Lease target, ByteBuffer memory,
                      boolean keepPin) {
        if (memory == null) throw new IllegalStateException("L1 is closed");
        if (expectedEpoch == EXHAUSTED || expectedEpoch != epoch.get() || value.length > maxEntryBytes) return -1;
        if (text != null) {
            checkKey(text);
            if (tail != null && (long) text.length() + 1 + tail.length() > maxKeyChars) {
                throw new IllegalArgumentException("L1 key exceeds bound");
            }
        }
        int keyLength = keyLength(text, tail);
        int first = set(key);
        int preferred = (int) (replacement.getAndIncrement() & 1);
        for (int attempt = 0; attempt < 2; attempt++) {
            int slot = first + ((preferred + attempt) & 1);
            if (getState(slot) != 0 || !casState(slot, 0L, WRITING)) continue;
            boolean keep = false;
            try {
                epochs[slot] = 0;
                boolean ascii = writeKey(memory, slotOffset(slot), text, tail);
                memory.put(payloadOffset(slot), value, 0, value.length);
                keys[slot] = key;
                keyLengths[slot] = (keyLength >= 0 && ascii) ? (keyLength | ASCII_KEY_FLAG) : keyLength;
                lengths[slot] = value.length; inserted[slot] = now;
                stale[slot] = status == CacheReadResult.Status.STALE_HIT;
                if (slab == null || epoch.get() != expectedEpoch) return -1;
                epochs[slot] = expectedEpoch;
                if (target != null) target.pin(this, memory, slot, payloadOffset(slot), value.length, version, status);
                keep = true;
                return slot;
            } finally {
                // Atomically clear the WRITING sign bit (adding Long.MIN_VALUE preserves any
                // concurrent reader's temporary +1 before it observes < 0 and unwinds).
                addState(slot, keep && (target != null || keepPin) ? (WRITING + 1L) : WRITING);
            }
        }
        return -1;
    }

    private static boolean isAscii(String s) {
        int len = s.length();
        for (int i = 0; i < len; i++) {
            if (s.charAt(i) > 0x7F) return false;
        }
        return true;
    }

    private static boolean writeKey(ByteBuffer memory, int offset, String text, String tail) {
        if (text == null) return false;
        int textLen = text.length();
        if (isAscii(text) && (tail == null || isAscii(tail))) {
            for (int i = 0; i < textLen; i++) {
                memory.put(offset + i, (byte) text.charAt(i));
            }
            if (tail != null) {
                int tailBase = offset + textLen;
                memory.put(tailBase, (byte) ':');
                tailBase++;
                int tailLen = tail.length();
                for (int i = 0; i < tailLen; i++) {
                    memory.put(tailBase + i, (byte) tail.charAt(i));
                }
            }
            return true;
        }
        for (int i = 0; i < textLen; i++) {
            memory.putChar(offset + (i << 1), text.charAt(i));
        }
        if (tail != null) {
            int tailBase = offset + (textLen << 1);
            memory.putChar(tailBase, ':');
            tailBase += 2;
            int tailLen = tail.length();
            for (int i = 0; i < tailLen; i++) {
                memory.putChar(tailBase + (i << 1), tail.charAt(i));
            }
        }
        return false;
    }

    private boolean sameKey(ByteBuffer memory, int slot, String text, String tail, int expectedLength) {
        int stored = keyLengths[slot];
        if (text == null) return stored == -1;
        if (stored < 0 || (stored & KEY_LEN_MASK) != expectedLength) return false;
        int offset = slotOffset(slot);
        int textLen = text.length();
        if ((stored & ASCII_KEY_FLAG) != 0) {
            if (!asciiEquals(memory, offset, text, textLen)) return false;
            if (tail != null) {
                int tailBase = offset + textLen;
                if (memory.get(tailBase) != (byte) ':') return false;
                return asciiEquals(memory, tailBase + 1, tail, tail.length());
            }
            return true;
        }
        if (!charsEqual(memory, offset, text, textLen)) return false;
        if (tail != null) {
            int tailBase = offset + (textLen << 1);
            if (memory.getChar(tailBase) != ':') return false;
            return charsEqual(memory, tailBase + 2, tail, tail.length());
        }
        return true;
    }

    private static boolean asciiEquals(ByteBuffer memory, int offset, String value, int len) {
        int i = 0;
        if (NATIVE_LITTLE_ENDIAN) {
            int unrolled8 = len & ~7;
            for (; i < unrolled8; i += 8) {
                long w = memory.getLong(offset + i);
                if ((w & 0xFFL) != value.charAt(i)
                        || ((w >>> 8) & 0xFFL) != value.charAt(i + 1)
                        || ((w >>> 16) & 0xFFL) != value.charAt(i + 2)
                        || ((w >>> 24) & 0xFFL) != value.charAt(i + 3)
                        || ((w >>> 32) & 0xFFL) != value.charAt(i + 4)
                        || ((w >>> 40) & 0xFFL) != value.charAt(i + 5)
                        || ((w >>> 48) & 0xFFL) != value.charAt(i + 6)
                        || ((w >>> 56) & 0xFFL) != value.charAt(i + 7)) {
                    return false;
                }
            }
        }
        for (; i < len; i++) {
            if ((memory.get(offset + i) & 0xFF) != value.charAt(i)) return false;
        }
        return true;
    }

    private static boolean charsEqual(ByteBuffer memory, int offset, String value, int len) {
        int i = 0;
        int unrolled = len & ~3;
        for (; i < unrolled; i += 4) {
            int base = offset + (i << 1);
            if (memory.getChar(base) != value.charAt(i)
                    || memory.getChar(base + 2) != value.charAt(i + 1)
                    || memory.getChar(base + 4) != value.charAt(i + 2)
                    || memory.getChar(base + 6) != value.charAt(i + 3)) {
                return false;
            }
        }
        for (; i < len; i++) {
            if (memory.getChar(offset + (i << 1)) != value.charAt(i)) return false;
        }
        return true;
    }

    private static int keyLength(String text, String tail) {
        return text == null ? -1 : text.length() + (tail == null ? 0 : 1 + tail.length());
    }

    private void checkKey(String key) {
        if (key == null || key.isEmpty() || key.length() > maxKeyChars) throw new IllegalArgumentException("L1 key exceeds bound");
    }
    private int set(long key) {
        return (((int) (key ^ (key >>> 32))) & setMask) << 1;
    }
    private int slotOffset(int slot) { return slot * slotStride; }
    private int payloadOffset(int slot) { return slot * slotStride + keyBytes; }

    /** Drops cache ownership only. Active leases keep memory alive; the JVM eventually frees the direct buffer. */
    @Override public void close() {
        int slabId;
        synchronized (this) {
            slab = null;
            slabId = nativeSlabId;
            nativeSlabId = -1;
        }
        invalidate();
        if (slabId > 0) {
            NativeRedisBridge.unregisterL1Slab(slabId);
        }
    }

    private static final class Snapshot extends CacheReadSnapshot {
        private VersionedL1Cache cache;
        private ByteBuffer memory;
        private final int slot, offset;
        Snapshot(VersionedL1Cache cache, ByteBuffer memory, int slot, int offset, int length,
                 String version, CacheReadResult.Status status) {
            super(status, version, length);
            this.cache = cache; this.memory = memory; this.slot = slot; this.offset = offset;
        }
        protected void copyTo(ByteBuffer out, int destination) { out.put(destination, memory, offset, length()); }
        protected ByteBuffer nativeBuffer() { return memory; }
        protected int nativeOffset() { return offset; }
        @Override
        protected int transferNativeL1Slot() {
            VersionedL1Cache owner = cache;
            ByteBuffer mem = memory;
            if (owner == null || mem == null) return 0;
            int slabId = owner.ensureNativeSlabId(mem);
            if (slabId <= 0) return 0;
            return NativeRedisBridge.borrowedL1SlotResponse(slabId, slot, offset, length());
        }
        @Override
        protected void detachTransferred() {
            cache = null;
            memory = null;
        }
        protected void release() {
            VersionedL1Cache previous = cache;
            cache = null; memory = null;
            previous.addState(slot, -1L);
        }
    }

    public static final class Lease implements CacheReadLease {
        private final long creatingThreadId = Thread.currentThread().threadId();
        private VersionedL1Cache cache;
        private ByteBuffer memory;
        private byte[] heap;
        private Thread owner;
        private String version;
        private CacheReadResult.Status status;
        private int slot, offset, length;

        private Lease() {}
        void requireDetached() {
            if (creatingThreadId != Thread.currentThread().threadId()) throw new IllegalStateException("Use a lease only on its creating thread");
            if (owner != null) throw new IllegalStateException("Close the current lease before reuse");
        }
        private void pin(VersionedL1Cache cache, ByteBuffer memory, int slot, int offset, int length,
                         String version, CacheReadResult.Status status) {
            this.cache = cache; this.memory = memory; this.slot = slot; this.offset = offset; this.length = length;
            this.version = version; this.status = status; owner = Thread.currentThread();
        }
        void result(String version, CacheReadResult.Status status, byte[] value, boolean ownedBytes) {
            requireDetached();
            byte[] owned = value == null || ownedBytes ? value : value.clone();
            this.heap = owned; this.length = owned == null ? 0 : owned.length;
            this.version = version; this.status = status; owner = Thread.currentThread();
        }
        private void requireOwner() {
            if (owner != Thread.currentThread()) throw new IllegalStateException("Lease is detached or owned by another thread");
        }
        @Override public CacheReadResult.Status status() { requireOwner(); return status; }
        @Override public String version() { requireOwner(); return version; }
        @Override public int length() { requireOwner(); return length; }
        @Override public byte get(int index) {
            requireOwner();
            Objects.checkIndex(index, length);
            return memory == null ? heap[index] : memory.get(offset + index);
        }
        @Override public void copyTo(byte[] destination, int destinationOffset) {
            requireOwner();
            Objects.checkFromIndexSize(destinationOffset, length, destination.length);
            if (memory != null) memory.get(offset, destination, destinationOffset, length);
            else if (heap != null) System.arraycopy(heap, 0, destination, destinationOffset, length);
        }
        @Override public byte[] bytes() {
            requireOwner();
            if (status != CacheReadResult.Status.HIT && status != CacheReadResult.Status.STALE_HIT) return null;
            byte[] copy = new byte[length]; copyTo(copy, 0); return copy;
        }
        /** Transfers the pin to an immutable owner that can be serialized/closed on another thread. */
        public CacheReadSnapshot transfer() {
            requireOwner();
            CacheReadSnapshot snapshot;
            if (memory != null) snapshot = new Snapshot(cache, memory, slot, offset, length, version, status);
            else snapshot = CacheReadSnapshot.takeOwnership(switch (status) {
                case HIT -> CacheReadResult.hit(heap);
                case STALE_HIT -> CacheReadResult.staleHit(heap);
                case MISS -> CacheReadResult.miss();
                case STALE -> CacheReadResult.stale();
                case CACHE_NOT_READY -> CacheReadResult.cacheNotReady();
            }, version);
            cache = null; memory = null; heap = null; version = null; status = null;
            offset = 0; length = 0; owner = null;
            return snapshot;
        }
        @Override public void close() {
            if (owner == null) return;
            requireOwner();
            VersionedL1Cache previous = cache;
            int previousSlot = slot;
            cache = null; memory = null; heap = null; version = null; status = null;
            offset = 0; length = 0; owner = null;
            if (previous != null) previous.addState(previousSlot, -1L);
        }
    }
}
