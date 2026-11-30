# 0.11.0: Lock-Free Versioned L1 Cache & Zero-Allocation Reader Fast Path

[English](RELEASE_NOTES_v0.11.0.md) | [Turkish](RELEASE_NOTES_v0.11.0.tr.md)

## Upgrade

Update the Maven dependency to `com.reactor:java-rust-cache:0.11.0` and align with
REST/platform `4.11.0`. If you use the cache code generator, update its classifier dependency
to `0.11.0` as well. Packaged natives are synchronized from `rust-spring` `38dbc92`;
Redis JNI ABI `6` is unchanged.

## What Changed

- **`VersionedL1Cache` fast path (`O-05`):** Eliminated `LongAdder` / `Striped64` JIT bloat
  and per-hit allocation overhead on versioned L1 cache hits, keeping OpenJ9 compilation
  in compact `warm` tiers instead of `profiled hot`/`very-hot` spikes.
- **Zero-allocation versioned reader lookups (`O-11`):** Optimized `L1VersionedJsonCacheReader`
  and `VersionedJsonCacheReader` hot paths to avoid redundant key formatting and intermediate
  allocations during cached reads.
- **Packaged natives:** Synchronized all four platform binaries (`linux-x64`, `linux-arm64`,
  `macos-arm64`, `windows-x64`) from `rust-spring` `38dbc92` (GLIBC `2.17` floor).

## Measurements

Verified on EmaTech concurrent paired A/B gate (`faz3-cache-c16`, OpenJ9 21 local JIT,
8/8 valid pairs, 0 errors):

- **RPS:** **+14.93%** mean (median **+12.31%**, 8/8 wins)
- **App CPU / request:** **-13.57%**
- **Memory:** steady RSS **-1.01 MiB**, post-idle anon **-0.90 MiB**, lifetime peak
  **-58.71 MiB** (`128.89 -> 70.18 MiB`)

These numbers apply to the measured cell above and are not a uniform guarantee for every route.
