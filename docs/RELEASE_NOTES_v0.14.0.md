# Java-Rust Cache 0.14.0

[English](RELEASE_NOTES_v0.14.0.md) | [Türkçe](RELEASE_NOTES_v0.14.0.tr.md)

`java-rust-cache` 0.14.0 introduces RESP2 pipelined async Redis read lanes, single-allocation pending async futures, and a streamlined L1 versioned reader aligned with REST/platform `4.14.0`.

### Highlights
- **Pipelined Async Reads & Futures:** Replaced per-request async timeout wrappers with single-allocation `PendingFuture` instances and paired them with RESP2 pipelined async read lanes, 32 KiB lock-free cluster routing, and wait-free deferred version lookups in the native runtime.
- **Performance:** Paired OpenJ9 21 benchmarks (`c=16`, 0 errors) show **+49.75% RPS** (`5,482 -> 8,200`), **-56.52% p99 latency** (`31.18 -> 13.16 ms`; pooled **-65.10%**), **-33.33% CPU/req**, **-29.60 MiB** measure peak RSS (`93.21 -> 63.60 MiB`), **-0.89 MiB** post-idle anon memory, and **-21.4% (-182.4 KB)** OpenJ9 JIT footprint.
- **Compatibility:** Update `com.reactor:java-rust-cache:0.14.0` (and its code generator classifier) alongside REST/platform `4.14.0`; Redis JNI ABI `6` is unchanged across packaged `linux-x64`, `linux-arm64`, `macos-arm64`, and `windows-x64` binaries (`rust-spring` `c2db915`, GLIBC `2.17`+).
