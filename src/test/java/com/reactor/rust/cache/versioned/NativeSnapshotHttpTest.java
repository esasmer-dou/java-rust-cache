package com.reactor.rust.cache.versioned;

import com.reactor.rust.bridge.NativeBridge;
import com.reactor.rust.bridge.RouteDef;
import com.reactor.rust.cache.api.CacheReadSnapshot;
import com.reactor.rust.cache.http.CacheResponses;
import com.reactor.rust.cache.internal.nativebridge.NativeRedisBridge;
import com.reactor.rust.http.RawResponse;
import com.reactor.rust.json.ManagedJsonBodyProducer;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import static com.reactor.rust.cache.api.CacheReadResult.Status.HIT;
import static org.junit.jupiter.api.Assertions.*;

/** Dedicated JVMs isolate native callbacks and the startup-only CacheResponses opt-in. No Redis needed. */
@EnabledIfSystemProperty(named = "reactor.test.native-snapshot-http", matches = "true")
public class NativeSnapshotHttpTest {
    private static final byte[] PAYLOAD = ("{\"name\":\"\u0130pek \ud83d\ude80 "
            + "snapshot-\u00e7".repeat(12000) + "\",\"version\":1}").getBytes(StandardCharsets.UTF_8);
    private static final byte[] REFRESHED = "{\"version\":2}".getBytes(StandardCharsets.UTF_8);
    private static volatile Exchange exchange;

    @TempDir Path directory;

    @Test
    void optInAndRealHyperSuccessAndDisconnectPreservePinnedL1Ownership() throws Exception {
        runFixture(false);
        runFixture(true);
    }

    private void runFixture(boolean enabled) throws Exception {
        Path log = directory.resolve("native-snapshot-" + enabled + ".log");
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xms8m", "-Xmx64m"));
        for (String key : System.getProperties().stringPropertyNames()) {
            if (key.equals("rust.lib.path") || key.equals("java.library.path") || key.startsWith("reactor.native.")) {
                command.add("-D" + key + "=" + System.getProperty(key));
            }
        }
        command.add("-Dreactor.cache.http.native-snapshot-enabled=" + enabled);
        command.addAll(List.of("-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                NativeSnapshotHttpTest.class.getName(), Boolean.toString(enabled)));
        Process child = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(child.waitFor(50, TimeUnit.SECONDS), () -> "Fixture timed out: " + readLog(log));
            assertEquals(0, child.exitValue(), () -> readLog(log));
        } finally {
            if (child.isAlive()) {
                child.destroy();
                if (!child.waitFor(3, TimeUnit.SECONDS)) {
                    child.destroyForcibly();
                    assertTrue(child.waitFor(3, TimeUnit.SECONDS), "Fixture did not stop");
                }
            }
        }
    }

    /** Also runnable directly on the remote test classpath, with a matching REST+Redis JNI binary. */
    public static void main(String[] args) throws Exception {
        if (!Boolean.parseBoolean(args[0])) {
            verifyCopyFallback();
            return;
        }
        System.setProperty("reactor.native.capabilities", "http,redis");
        System.setProperty("reactor.rust.jni.workers", "1");
        System.setProperty("reactor.rust.runtime.worker-threads", "1");
        System.setProperty("reactor.rust.http.http1-only-enabled", "false");
        NativeBridge.configureRuntimeFromProperties();
        assertTrue(NativeRedisBridge.supportsBorrowedSnapshotResponse(), "Fresh REST+Redis snapshot JNI exports required");
        NativeBridge.passNativeBridgeClass(Callbacks.class);
        NativeBridge.registerRoutes(List.of(new RouteDef("GET", "/snapshot", 1, "java.lang.Void", "java.lang.String",
                true, false, false, false, false, 0L, 262144L)));
        int port = NativeBridge.startHttpServerAndGetPort(0);
        try {
            verifyHttpLifecycle(port, false);
            verifyHttpLifecycle(port, true);
            verifyTemporaryBufferLifecycle(port);
        } finally {
            assertTrue(NativeBridge.stopHttpServer());
        }
    }

    private static VersionedL1Cache cache() {
        return new VersionedL1Cache(new VersionedL1Cache.Options(2, 262144, 32, 10, 1024 * 1024));
    }

    private static void verifyTemporaryBufferLifecycle(int port) throws Exception {
        var releases = new AtomicInteger();
        var snapshot = new CacheReadSnapshot(HIT, "1", PAYLOAD.length) {
            protected ByteBuffer nativeBuffer() { return ByteBuffer.allocateDirect(PAYLOAD.length).put(PAYLOAD); }
            protected void copyTo(ByteBuffer out, int offset) { fail("Native transfer must not copy into the HTTP frame"); }
            protected void release() { releases.incrementAndGet(); }
        };
        var current = new Exchange(snapshot);
        exchange = current;
        try (var http = new PausedHttp2(port)) {
            http.awaitResponseHeaders();
            snapshot.close();
            current.response.close();
            System.gc();
            assertEquals(0, releases.get(), "A zero-window stream still owns the temporary direct buffer");
            assertArrayEquals(PAYLOAD, http.finishBody(PAYLOAD.length));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (releases.get() == 0 && System.nanoTime() < deadline) Thread.sleep(10);
            assertEquals(1, releases.get());
            assertEquals(1, current.calls.get());
        } finally {
            exchange = null;
            if (current.response != null) current.response.close();
            snapshot.close();
        }
    }

    private static void verifyCopyFallback() {
        try (var cache = cache();
             var snapshot = cache.storeAndSnapshot(1, null, null, cache.epoch(), 1000, REFRESHED, "v2", HIT)) {
            assertNotNull(snapshot);
            var response = CacheResponses.ownedJson(snapshot, "missing", "not_ready");
            var producer = assertInstanceOf(ManagedJsonBodyProducer.class, response.getBody());
            assertEquals(-REFRESHED.length, producer.write(ByteBuffer.allocate(1), 0));
            assertEquals(1, cache.activeBorrows(), "Overflow must retain the original snapshot for retry");
            ByteBuffer out = ByteBuffer.allocate(REFRESHED.length);
            assertEquals(REFRESHED.length, producer.write(out, 0));
            assertArrayEquals(REFRESHED, out.array());
            assertEquals(0, cache.activeBorrows());
            producer.close();
            snapshot.close();
            assertEquals(0, cache.activeBorrows());
        }
    }

    private static void verifyHttpLifecycle(int port, boolean disconnect) throws Exception {
        try (var cache = cache()) {
            long epoch = cache.epoch();
            var snapshot = cache.storeAndSnapshot(1, null, null, epoch, 1000, PAYLOAD, "v1", HIT);
            assertNotNull(snapshot);
            var witness = cache.snapshot(1, null, null, epoch, 1000, "v1", HIT);
            assertNotNull(witness);
            CacheReadSnapshot refreshed = null;
            var current = new Exchange(snapshot);
            exchange = current;
            try (var http = new PausedHttp2(port)) {
                http.awaitResponseHeaders();
                assertEquals(1, current.calls.get(), "Business callback must not be replayed");
                assertNotNull(current.response);
                assertEquals(2, cache.activeBorrows(), "Hyper must retain its pin while its stream window is zero");
                snapshot.close();
                current.response.close();
                assertEquals(2, cache.activeBorrows(), "Java abort cleanup cannot revoke a body already owned by Hyper");
                assertThrows(IllegalStateException.class, snapshot::tryTransferNativeResponse);

                // Two-way collision pressure cannot overwrite either pinned slot, even after TTL/version expiry.
                try (var occupied = cache.storeAndSnapshot(2, null, null, epoch, 1000, REFRESHED, "v1", HIT)) {
                    assertNotNull(occupied);
                    assertEquals(3, cache.activeBorrows());
                    assertNull(cache.storeAndSnapshot(3, null, null, epoch, 1000, REFRESHED, "v1", HIT));
                    assertNull(cache.snapshot(1, null, null, epoch, 1010, "v1", HIT), "TTL blocks new borrows only");
                    cache.invalidate();
                }
                refreshed = cache.storeAndSnapshot(1, null, null, cache.epoch(), 1010, REFRESHED, "v2", HIT);
                assertNotNull(refreshed);
                assertNull(cache.snapshot(1, null, null, epoch, 1000, "v1", HIT));
                assertNull(cache.storeAndSnapshot(3, null, null, cache.epoch(), 1010, REFRESHED, "v2", HIT));
                assertEquals(3, cache.activeBorrows());
                ByteBuffer fresh = ByteBuffer.allocate(REFRESHED.length);
                assertEquals(REFRESHED.length, refreshed.writeTo(fresh, 0));
                assertArrayEquals(REFRESHED, fresh.array());

                if (disconnect) {
                    assertArrayEquals(java.util.Arrays.copyOf(PAYLOAD, 1024), http.prefixBody(1024));
                    assertEquals(3, cache.activeBorrows(), "Partial socket consumption must retain the remaining body");
                    cache.close(); // Dropping slab ownership must not revoke the in-flight response either.
                    assertTrue(cache.isClosed());
                    assertEquals(3, cache.activeBorrows());
                    http.resetConnection();
                } else {
                    assertArrayEquals(PAYLOAD, http.finishBody(PAYLOAD.length));
                }
                awaitPins(cache, 2);
                // The witness pins the same old slot: a double native release would produce 1, not 2.
                snapshot.close();
                current.response.close();
                NativeBridge.discardNativeResponse(current.response.getNativeId());
                assertEquals(2, cache.activeBorrows(), "Transferred body must release exactly one L1 pin");
                witness.close();
                assertEquals(1, cache.activeBorrows());
                refreshed.close();
                assertEquals(0, cache.activeBorrows());
            } finally {
                exchange = null;
                if (current.response != null) current.response.close();
                snapshot.close();
                witness.close();
                if (refreshed != null) refreshed.close();
            }
            assertEquals(0, cache.activeBorrows());
        }
    }

    private static void awaitPins(VersionedL1Cache cache, long expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (cache.activeBorrows() != expected && System.nanoTime() < deadline) Thread.sleep(10);
        assertEquals(expected, cache.activeBorrows(), "Hyper did not release exactly its response pin");
    }

    private static String readLog(Path log) {
        try { return Files.readString(log); }
        catch (Exception failure) { return failure.toString(); }
    }

    private static final class Exchange {
        final CacheReadSnapshot snapshot;
        final AtomicInteger calls = new AtomicInteger();
        volatile RawResponse response;
        Exchange(CacheReadSnapshot snapshot) { this.snapshot = snapshot; }
    }

    /** NativePrimitiveHttpTest callback pattern, existing native-handle frame; no payload copied into out. */
    public static final class Callbacks {
        public static int handleRustBodylessRequestIntoBuffer(int id, ByteBuffer out, int offset, int capacity,
                                                               String path, String query, String headers) {
            Exchange current = exchange;
            assertNotNull(current);
            assertEquals(1, current.calls.incrementAndGet());
            var response = CacheResponses.ownedJson(current.snapshot, "missing", "not_ready");
            RawResponse raw = assertInstanceOf(RawResponse.class, response.getBody());
            current.response = raw;
            assertTrue(raw.ownsNativeResponse());
            assertTrue(raw.getNativeId() > 0);
            assertEquals(0, raw.getBody().length);
            assertEquals(0, raw.getEncodedHeaders().length);
            assertTrue(capacity >= 18);
            out.position(offset);
            out.put("RJSTAT1!".getBytes(StandardCharsets.US_ASCII)).putShort((short) 200).putInt(0).putInt(raw.getNativeId());
            return 18;
        }
    }

    /** Tiny test-only HTTP/2 peer. A zero stream window deterministically pins Hyper, unlike TCP buffer timing. */
    private static final class PausedHttp2 implements AutoCloseable {
        private final Socket socket = new Socket();
        private final InputStream in;
        private final OutputStream out;

        PausedHttp2(int port) throws Exception {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 3000);
            socket.setSoTimeout(10000);
            in = socket.getInputStream();
            out = socket.getOutputStream();
            out.write("PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            send(4, 0, 0, new byte[]{0, 4, 0, 0, 0, 0}); // SETTINGS_INITIAL_WINDOW_SIZE = 0.
            var headers = new ByteArrayOutputStream();
            headers.write(0x82); // Indexed :method GET.
            headers.write(0x86); // Indexed :scheme http.
            headers.write(0x01); // Literal :authority, indexed name; strings are not Huffman encoded.
            literal(headers, "127.0.0.1:" + port);
            headers.write(0x04); // Literal :path, indexed name.
            literal(headers, "/snapshot");
            send(1, 5, 1, headers.toByteArray()); // END_HEADERS | END_STREAM (bodyless request).
        }

        void awaitResponseHeaders() throws Exception {
            for (int i = 0; i < 32; i++) {
                Frame frame = receive();
                if (control(frame)) continue;
                assertEquals(1, frame.type(), "Expected response HEADERS");
                assertEquals(1, frame.stream());
                assertTrue((frame.flags() & 4) != 0, "Fixture expects one bounded header block");
                assertEquals(0, frame.flags() & 1, "Nonempty body must wait for flow-control credit");
                assertTrue(frame.bytes().length > 0);
                assertEquals(0x88, frame.bytes()[0] & 255, "Expected indexed :status 200");
                return;
            }
            fail("No response HEADERS");
        }

        byte[] finishBody(int length) throws Exception {
            byte[] credit = ByteBuffer.allocate(4).putInt(length).array();
            send(8, 0, 0, credit);
            send(8, 0, 1, credit);
            return receiveBody(length, true);
        }

        byte[] prefixBody(int length) throws Exception {
            send(8, 0, 1, ByteBuffer.allocate(4).putInt(length).array());
            return receiveBody(length, false);
        }

        private byte[] receiveBody(int length, boolean complete) throws Exception {
            var body = new ByteArrayOutputStream(length);
            for (int i = 0; i < 128; i++) {
                Frame frame = receive();
                if (control(frame)) continue;
                assertEquals(0, frame.type(), "Expected DATA, not reset/GOAWAY/trailers");
                assertEquals(1, frame.stream());
                int start = (frame.flags() & 8) == 0 ? 0 : 1;
                int padding = start == 0 ? 0 : frame.bytes()[0] & 255;
                assertTrue(frame.bytes().length >= start + padding);
                body.write(frame.bytes(), start, frame.bytes().length - start - padding);
                assertTrue(body.size() <= length, "Response exceeded the bounded L1 payload");
                if ((frame.flags() & 1) != 0) {
                    assertTrue(complete, "Partial response must remain open before the reset");
                    assertEquals(length, body.size());
                    return body.toByteArray();
                }
                if (!complete && body.size() == length) return body.toByteArray();
            }
            throw new AssertionError("No END_STREAM within bounded frame count");
        }

        private boolean control(Frame frame) throws Exception {
            if (frame.type() == 4 || frame.type() == 6) {
                assertEquals(0, frame.stream());
                if ((frame.flags() & 1) == 0) send(frame.type(), 1, 0, frame.type() == 4 ? new byte[0] : frame.bytes());
                return true;
            }
            return frame.type() == 8 && frame.stream() == 0;
        }

        private Frame receive() throws Exception {
            byte[] header = readExactly(9);
            int length = (header[0] & 255) << 16 | (header[1] & 255) << 8 | header[2] & 255;
            assertTrue(length <= 65536, "Unbounded HTTP/2 test frame");
            return new Frame(header[3] & 255, header[4] & 255,
                    ByteBuffer.wrap(header, 5, 4).getInt() & 0x7fffffff, readExactly(length));
        }

        private byte[] readExactly(int length) throws Exception {
            byte[] bytes = in.readNBytes(length);
            if (bytes.length != length) throw new EOFException("HTTP/2 connection ended before its frame");
            return bytes;
        }

        private void send(int type, int flags, int stream, byte[] bytes) throws Exception {
            out.write(new byte[]{(byte) (bytes.length >>> 16), (byte) (bytes.length >>> 8), (byte) bytes.length,
                    (byte) type, (byte) flags, (byte) (stream >>> 24), (byte) (stream >>> 16),
                    (byte) (stream >>> 8), (byte) stream});
            out.write(bytes);
            out.flush();
        }

        private static void literal(ByteArrayOutputStream target, String value) {
            byte[] bytes = value.getBytes(StandardCharsets.US_ASCII);
            assertTrue(bytes.length < 127);
            target.write(bytes.length);
            target.writeBytes(bytes);
        }

        void resetConnection() throws Exception { socket.setSoLinger(true, 0); socket.close(); }
        @Override public void close() throws Exception { socket.close(); }
        private record Frame(int type, int flags, int stream, byte[] bytes) {}
    }
}
