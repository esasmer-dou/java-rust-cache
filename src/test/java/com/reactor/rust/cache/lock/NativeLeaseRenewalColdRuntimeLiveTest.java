package com.reactor.rust.cache.lock;

import com.reactor.rust.cache.config.RustCacheConfig;
import com.reactor.rust.cache.core.RedisCacheException;
import com.reactor.rust.cache.core.RustCaches;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Must have its own fresh JVM: no async Redis call may precede this test. */
@EnabledIfSystemProperty(named = "reactor.cache.redis.integration", matches = "true")
class NativeLeaseRenewalColdRuntimeLiveTest {
    @Test
    void coldRuntimeRejectsBeforeBusinessWithoutStartingOne() {
        try (var cache = RustCaches.create(RustCacheConfig.builder()
                .host(System.getProperty("reactor.cache.redis.integration.host", "127.0.0.1"))
                .port(Integer.getInteger("reactor.cache.redis.integration.port", 6379))
                .snapshotBatchEnabled(true).build()); var locks = new RustCacheLocks(cache, true)) {
            String name = "cold-native-renew:{" + UUID.randomUUID() + "}";
            var calls = new AtomicInteger();
            var error = assertThrows(RedisCacheException.class, () -> locks.runSnapshotChecked(
                    name, 600, name + ":fence", lease -> calls.incrementAndGet()));
            assertNotNull(error.getCause());
            assertTrue(error.getCause().getMessage().contains("already running Redis async runtime"));
            assertEquals(0, calls.get());
            assertEquals(0, locks.renewalPoolSizeForTest());
            assertNull(cache.getString("lock:" + name));
        }
    }
}
