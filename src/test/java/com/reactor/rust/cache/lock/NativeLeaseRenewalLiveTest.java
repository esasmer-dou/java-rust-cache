package com.reactor.rust.cache.lock;

import com.reactor.rust.cache.config.RustCacheConfig;
import com.reactor.rust.cache.core.RedisCacheException;
import com.reactor.rust.cache.core.RustCache;
import com.reactor.rust.cache.core.RustCaches;
import com.reactor.rust.cache.internal.nativebridge.NativeRedisBridge;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.charset.StandardCharsets;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Run only on EmaTech, with a freshly built native library and a standalone Redis fixture. */
@EnabledIfSystemProperty(named = "reactor.cache.redis.integration", matches = "true")
@Timeout(15)
class NativeLeaseRenewalLiveTest {
    private RustCache cache() {
        return RustCaches.create(RustCacheConfig.builder()
                .host(System.getProperty("reactor.cache.redis.integration.host", "127.0.0.1"))
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379))
                .writeConnections(1).maxWriteInflight(1)
                .snapshotBatchEnabled(true).build());
    }

    private static String name() { return "native-renew:{" + UUID.randomUUID() + "}"; }

    private static void existingRuntime(RustCache cache) throws Exception {
        // Only a genuine async read may start the existing runtime. Renewal must not start one.
        cache.getBytesAsync("p13:runtime-probe").get(5, TimeUnit.SECONDS);
    }

    @Test
    void inlineAsyncCallbackRejectsControlWithoutLosingOwnersOrPendingOperations() throws Exception {
        try (var cache = cache(); var locks = new RustCacheLocks(cache, true);
             var server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
             var callbacks = RustCaches.create(RustCacheConfig.builder()
                     .host("127.0.0.1").port(server.getLocalPort()).build())) {
            existingRuntime(cache);
            server.setSoTimeout(5_000);
            var received = new CountDownLatch(1);
            var reply = new CountDownLatch(1);
            var serverDone = new CompletableFuture<Void>();
            Thread peer = new Thread(() -> {
                try (var socket = server.accept()) {
                    socket.setSoTimeout(5_000);
                    var input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                    assertEquals("*2", input.readLine());
                    assertEquals("$3", input.readLine());
                    assertEquals("GET", input.readLine());
                    assertNotNull(input.readLine());
                    assertNotNull(input.readLine());
                    received.countDown();
                    assertTrue(reply.await(5, TimeUnit.SECONDS));
                    socket.getOutputStream().write("$-1\r\n".getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().flush();
                    serverDone.complete(null);
                } catch (Throwable error) {
                    serverDone.completeExceptionally(error);
                }
            }, "p13-delayed-test-peer");
            peer.setDaemon(true);
            peer.start();
            var clientId = new AtomicInteger();
            cache.installPublicEdgePolicies(clientId::set);
            String name = name();
            String rawKey = name + ":raw";
            assertTrue(cache.beginSnapshot(rawKey, "raw-owner", name + ":raw-fence", 30_000) > 0);
            long rawHandle = cache.startNativeSnapshotRenewal(rawKey, "raw-owner", 30_000);
            try {
                assertTrue(locks.runSnapshotChecked(name, 30_000, name + ":fence", lease -> {
                    var read = callbacks.getBytesAsync("p13:delayed");
                    assertTrue(received.await(5, TimeUnit.SECONDS));
                    assertFalse(read.isDone(), "Register the dependent before the native reply is released");
                    var checked = read.thenRun(() -> {
                        assertRejected(() -> cache.startNativeSnapshotRenewal(rawKey, "raw-owner", 30_000));
                        assertRejected(() -> NativeRedisBridge.stopLeaseRenewal(rawHandle));
                        assertRejected(() -> lease.startNativeRenewal(30_000));
                        assertRejected(lease::close);
                        assertRejected(() -> lease.commitSnapshot(name + ":current", lease.snapshotFence(),
                                "v1", 30_000, new String[] { name + ":meta" }, new byte[][] { new byte[] { '{', '}' } }));
                        assertRejected(() -> lease.commitOwnedSnapshot(0, lease.snapshotFence()));
                        assertRejected(() -> locks.runSnapshotChecked(name + ":new", 30_000,
                                name + ":new-fence", ignored -> fail("Business must not start")));
                        assertRejected(locks::close);
                        assertRejected(cache::close);
                        assertRejected(() -> NativeRedisBridge.closeClient(clientId.get()));
                        assertRejected(callbacks::close);
                        assertTrue(NativeRedisBridge.leaseRenewalValid(rawHandle));
                    });
                    // Rejection must happen before monitor acquisition, not just before native drain.
                    synchronized (cache) {
                        synchronized (lease) {
                            reply.countDown();
                            checked.get(3, TimeUnit.SECONDS);
                        }
                    }
                    serverDone.get(3, TimeUnit.SECONDS);
                    assertNull(read.get());
                    lease.ensureValid();
                    assertNull(cache.getString("lock:" + name + ":new"));
                    assertNull(cache.getString(name + ":current"));
                }));
                assertTrue(NativeRedisBridge.stopLeaseRenewal(rawHandle));
                assertFalse(NativeRedisBridge.stopLeaseRenewal(rawHandle));
                assertTrue(cache.releaseLock(rawKey, "raw-owner"));
                try (var next = locks.tryAcquire(name, 600)) { assertNotNull(next); }
                cache.setString(name + ":after", "ok", 1_000);
                assertEquals("ok", cache.getString(name + ":after"));
            } finally {
                reply.countDown();
                NativeRedisBridge.stopLeaseRenewal(rawHandle);
                cache.releaseLock(rawKey, "raw-owner");
            }
        }
    }

    private static void assertRejected(org.junit.jupiter.api.function.Executable operation) {
        var error = assertThrows(RedisCacheException.class, operation);
        assertTrue(error.getMessage().contains("Redis runtime"), error::getMessage);
    }

    @Test
    void renewsLongBusinessWorkAndDrainsBeforeAtomicCommitWithoutAJavaTimer() throws Exception {
        try (var cache = cache(); var competitor = cache(); var locks = new RustCacheLocks(cache, true)) {
            existingRuntime(cache);
            String name = name();
            assertTrue(locks.runSnapshotChecked(name, 600, name + ":fence", lease -> {
                Thread.sleep(1_500);
                lease.ensureValid();
                assertEquals(0, locks.renewalPoolSizeForTest());
                assertEquals(0, locks.renewalQueueSizeForTest());
                assertEquals(0, locks.renewalSchedulesForTest());
                try (var other = competitor.locks().tryAcquire(name, 600)) {
                    assertNull(other, "The same owner must survive well beyond the initial TTL");
                }
                assertThrows(IllegalStateException.class, () -> lease.renew(600));
                assertEquals(2, lease.commitSnapshot(name + ":current", lease.snapshotFence(), "v1", 60_000,
                        new String[] { name + ":meta" }, new byte[][] { "{}".getBytes(StandardCharsets.UTF_8) }));
                assertFalse(lease.isValid(), "Successful commit closes and releases the lease");
            }));
            assertNull(cache.getString("lock:" + name));
            assertTrue(cache.getString(name + ":current").endsWith("|v1"));
            // One shared connection remains usable after async->sync socket return.
            cache.setString(name + ":after", "ok", 1_000);
            assertEquals("ok", cache.getString(name + ":after"));
        }
    }

    @Test
    void ownershipLossIsTerminalAndCannotPublishOrDeleteTheNewOwner() throws Exception {
        try (var cache = cache(); var competitor = cache(); var locks = new RustCacheLocks(cache, true)) {
            existingRuntime(cache);
            String name = name();
            try (var owner = competitor.locks().tryAcquire(name + ":placeholder", 30_000)) {
                assertNotNull(owner);
                assertThrows(RedisCacheException.class, () -> locks.runSnapshotChecked(
                        name, 600, name + ":fence", lease -> {
                            competitor.delete("lock:" + name);
                            try (var replacement = competitor.locks().tryAcquire(name, 30_000)) {
                                assertNotNull(replacement);
                                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
                                while (lease.isValid() && System.nanoTime() - deadline < 0) Thread.sleep(10);
                                assertFalse(lease.isValid());
                                assertThrows(RedisCacheException.class, () -> lease.commitSnapshot(
                                        name + ":current", lease.snapshotFence(), "stale", 60_000,
                                        new String[] { name + ":meta" }, new byte[][] { new byte[] { '{', '}' } }));
                                lease.close();
                                assertNotNull(competitor.getString("lock:" + name));
                                replacement.ensureValid();
                            }
                            lease.ensureValid();
                        }));
                assertNull(cache.getString(name + ":current"));
            }
        }
    }

    @Test
    void businessErrorKeepsItsIdentityAndReleasesExactlyOnce() throws Exception {
        try (var cache = cache(); var locks = new RustCacheLocks(cache, true)) {
            existingRuntime(cache);
            String name = name();
            var fatal = new AssertionError("business failure");
            assertSame(fatal, assertThrows(AssertionError.class, () -> locks.runSnapshotChecked(
                    name, 600, name + ":fence", lease -> { throw fatal; })));
            assertNull(cache.getString("lock:" + name));
            try (var again = cache.locks().tryAcquire(name, 600)) { assertNotNull(again); }
        }
    }

    @Test
    void unsupportedLegacyAndTinyLeasePathsRejectBeforeBusiness() throws Exception {
        try (var cache = cache(); var locks = new RustCacheLocks(cache, true)) {
            existingRuntime(cache);
            var calls = new AtomicInteger();
            assertThrows(RedisCacheException.class, () -> locks.runOnce(name(), 600, calls::incrementAndGet));
            String name = name();
            assertThrows(RedisCacheException.class, () -> locks.runSnapshotChecked(
                    name, 299, name + ":fence", lease -> calls.incrementAndGet()));
            assertEquals(0, calls.get());
            assertNull(cache.getString("lock:" + name));
        }
    }

    @Test
    void managerCloseStopsRenewalAndClosesTheActiveLease() throws Exception {
        try (var cache = cache(); var locks = new RustCacheLocks(cache, true)) {
            existingRuntime(cache);
            String name = name();
            assertThrows(RedisCacheException.class, () -> locks.runSnapshotChecked(
                    name, 600, name + ":fence", lease -> {
                        locks.close();
                        assertFalse(lease.isValid());
                        assertNull(cache.getString("lock:" + name));
                        lease.ensureValid();
                    }));
            assertEquals(0, locks.renewalPoolSizeForTest());
        }
    }

    @Test
    void clientCloseDrainsEvenWhenNoJavaLockManagerOwnsTheHandle() throws Exception {
        try (var cache = cache(); var competitor = cache()) {
            existingRuntime(cache);
            String name = name();
            String owner = "p13-owner-" + UUID.randomUUID();
            assertTrue(cache.beginSnapshot("lock:" + name, owner, name + ":fence", 600) > 0);
            long handle = cache.startNativeSnapshotRenewal("lock:" + name, owner, 600);
            assertTrue(NativeRedisBridge.leaseRenewalValid(handle));
            cache.close();
            assertFalse(NativeRedisBridge.leaseRenewalValid(handle));
            assertFalse(NativeRedisBridge.stopLeaseRenewal(handle));
            Thread.sleep(1_000);
            try (var next = competitor.locks().tryAcquire(name, 600)) {
                assertNotNull(next, "Closed client must never keep renewing the detached lease");
            }
        }
    }
}
