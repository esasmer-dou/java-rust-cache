# Java-Rust Cache 0.13.0

[English](RELEASE_NOTES_v0.13.0.md) | [Türkçe](RELEASE_NOTES_v0.13.0.tr.md)

`java-rust-cache` 0.13.0 introduces wait-free L1 snapshot pinning, lock-free Redis fast paths, and alignment with REST/platform 4.13.0 to deliver higher throughput with a lower memory footprint.

### Highlights
- **Concurrency & Caching:** Wait-free L1 snapshot pinning, cache-line padded stripe counters, lock-free async completion slots, and bulk async `GET` batching eliminate hot-path contention.
- **Performance:** Paired OpenJ9 21 benchmarks show +20.61% RPS (3,058 to 3,694), -18.32% p90 latency, -16.89% CPU per request, -13.14 MiB peak memory, and -12.3% (-157.6 KB) JIT footprint.
- **Compatibility:** Update `com.reactor:java-rust-cache:0.13.0` (and the code generator classifier) alongside REST/platform `4.13.0`; Redis JNI ABI `6` is unchanged across packaged `linux-x64`, `linux-arm64`, `macos-arm64`, and `windows-x64` binaries (GLIBC 2.17+).
