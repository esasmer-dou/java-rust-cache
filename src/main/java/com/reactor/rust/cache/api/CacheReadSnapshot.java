package com.reactor.rust.cache.api;

import java.nio.ByteBuffer;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Objects;
import com.reactor.rust.cache.internal.nativebridge.NativeRedisBridge;
import com.reactor.rust.cache.core.RedisCacheException;

/** Transferable immutable payload ownership. No raw array/buffer escapes; close after consumption. */
public abstract non-sealed class CacheReadSnapshot implements CacheReadValue, AutoCloseable {
    private static final VarHandle STATE;
    static {
        try {
            STATE = MethodHandles.lookup().findVarHandle(CacheReadSnapshot.class, "state", int.class);
        } catch (ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }
    private volatile int state; // open, writing, closed, close-after-write, native
    private ByteBuffer transferredBuffer;
    private final CacheReadResult.Status status;
    private final String version;
    private final int length;

    protected CacheReadSnapshot(CacheReadResult.Status status, String version, int length) {
        this.status = Objects.requireNonNull(status, "status");
        if (length < 0) throw new IllegalArgumentException("Negative snapshot length");
        this.version = version;
        this.length = length;
    }

    public final CacheReadResult.Status status() { return status; }
    public final String version() { return version; }
    public final int length() { return length; }
    public final boolean hit() { return status == CacheReadResult.Status.HIT || status == CacheReadResult.Status.STALE_HIT; }

    /** Copies into the response buffer, not into an intermediate payload array. */
    public final int writeTo(ByteBuffer out, int offset) {
        beginWrite();
        try {
            Objects.checkFromIndexSize(offset, 0, out.capacity());
            if (length > out.capacity() - offset) return -length;
            copyTo(out, offset);
            return length;
        } finally {
            if (finishWrite(false)) release();
        }
    }

    /** Closes after a successful copy; capacity overflow retains ownership for retry. */
    public final int writeAndCloseTo(ByteBuffer out, int offset) {
        beginWrite();
        try {
            Objects.checkFromIndexSize(offset, 0, out.capacity());
            if (length > out.capacity() - offset) {
                if (finishWrite(false)) release();
                return -length;
            }
            copyTo(out, offset);
        } catch (RuntimeException | Error failure) {
            if (state != 2 && finishWrite(false)) release();
            throw failure;
        }
        // A successful one-shot writer alone owns states 1/3; no reopen CAS is needed.
        state = 2;
        release();
        return length;
    }

    protected abstract void copyTo(ByteBuffer out, int offset);
    protected abstract void release();

    protected ByteBuffer nativeBuffer() { return null; }
    protected int nativeOffset() { return 0; }
    /** Optional zero-callback off-heap L1 slot transfer; returns native response id > 0 or 0 for fallback. */
    protected int transferNativeL1Slot() { return 0; }
    /** Detaches Java references after a direct off-heap pin handoff (Rust owns the pin decrement). */
    protected void detachTransferred() {}

    private void beginWrite() {
        if (!STATE.compareAndSet(this, 0, 1)) {
            throw new IllegalStateException("Snapshot is closed or already being written");
        }
    }

    private boolean finishWrite(boolean closeAfterCopy) {
        if (!closeAfterCopy && STATE.compareAndSet(this, 1, 0)) return false;
        // Only the writer may release states 1/3; cancellation merely requests close.
        state = 2;
        return true;
    }

    /** Transfers a pinned direct snapshot; zero means the existing copy path remains necessary. */
    public final int tryTransferNativeResponse() {
        if (!hit() || !NativeRedisBridge.supportsBorrowedSnapshotResponse()) return 0;
        beginWrite();
        try {
            int directL1Id = transferNativeL1Slot();
            if (directL1Id > 0) {
                state = 2;
                detachTransferred();
                return directL1Id;
            }
            ByteBuffer buffer = nativeBuffer();
            if (buffer == null) {
                if (finishWrite(false)) release();
                return 0;
            }
            int offset = nativeOffset();
            // A single native owner reference also roots temporary direct buffers.
            transferredBuffer = buffer;
            // Publish ownership before JNI: even an immediate native drop can release once.
            // The writer alone owns states 1/3; concurrent close cannot release either state.
            state = 4;
            int id = NativeRedisBridge.borrowedPinnedSnapshotResponse(buffer, offset, length, this);
            if (id <= 0) throw new RedisCacheException("Native snapshot registration failed");
            return id;
        } catch (RuntimeException | Error failure) {
            // Validation may fail before Rust creates an owner; a native failure may already
            // have called back. Both paths converge on the same exactly-once release.
            if ((int) STATE.getAndSet(this, 2) != 2) {
                try { release(); } finally { transferredBuffer = null; }
            }
            throw failure;
        }
    }

    // Called only by the native body owner, including registration failure and abandoned responses.
    @SuppressWarnings("unused")
    private void releaseTransferred() {
        if (STATE.compareAndSet(this, 4, 2)) {
            try { release(); } finally { transferredBuffer = null; }
        }
    }

    @Override public final void close() {
        for (;;) {
            int current = state;
            if (current >= 2) return;
            if (STATE.compareAndSet(this, current, current == 0 ? 2 : 3)) {
                if (current == 0) release();
                return;
            }
        }
    }

    /** Transfers ownership of a fresh result. The caller must not subsequently mutate its bytes. */
    public static CacheReadSnapshot takeOwnership(CacheReadResult result) {
        return takeOwnership(result, null);
    }

    /** Transfers a fresh result together with a known version; remote readers may leave it null. */
    public static CacheReadSnapshot takeOwnership(CacheReadResult result, String version) {
        return new Heap(result, version);
    }

    private static final class Heap extends CacheReadSnapshot {
        private byte[] bytes;
        Heap(CacheReadResult result, String version) {
            super(result.status(), version, result.hit() ? result.bytes().length : 0);
            bytes = result.hit() ? result.bytes() : null;
        }
        protected void copyTo(ByteBuffer out, int offset) {
            if (bytes != null) out.put(offset, bytes, 0, bytes.length);
        }
        protected void release() { bytes = null; }
    }
}
