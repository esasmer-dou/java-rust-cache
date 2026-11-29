package com.reactor.rust.cache.lock;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NativeLeaseRenewalTest {
    @Test
    void nativeRenewalIsExplicitAndDefaultOff() {
        assertFalse(RustCacheLocks.nativeRenewalEnabled(null));
        assertFalse(RustCacheLocks.nativeRenewalEnabled(""));
        assertFalse(RustCacheLocks.nativeRenewalEnabled("false"));
        assertFalse(RustCacheLocks.nativeRenewalEnabled("1"));
        assertFalse(RustCacheLocks.nativeRenewalEnabled("automatic"));
        assertTrue(RustCacheLocks.nativeRenewalEnabled("true"));
        assertTrue(RustCacheLocks.nativeRenewalEnabled(" TRUE "));
    }
}
