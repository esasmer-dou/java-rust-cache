# 0.13.0: Wait-Free L1 Pins, Padded Stripes, Lock-Free Redis Fast Paths & REST 4.13.0 Alignment

[English](RELEASE_NOTES_v0.13.0.md) | [Turkish](RELEASE_NOTES_v0.13.0.tr.md)

## Upgrade

Update the Maven dependency to `com.reactor:java-rust-cache:0.13.0` and align with
REST/platform `4.13.0`. If you use the cache code generator, update its classifier dependency
to `0.13.0` as well. Packaged natives are synchronized from `rust-spring` `d72c2ae`
(`Native Build #49013996494`); Redis JNI ABI `6` is unchanged (`K-001`).

## What Changed

- **Wait-free `VersionedL1Cache` pins & cache-line padded state/stripes (`M-05`):**
  Eliminated lock contention on L1 snapshot pinning, padded hot state/stripe counters to
  prevent false sharing, cached the native ABI version probe, and replaced pending async
  completion lookup with lock-free slots.
- **Lock-free Rust Redis & `edge_cache` fast paths (`M-05`, `rust-spring` `d72c2ae`):**
  Added wait-free `fast_clients()` slots, bulk async `GET` batching, and streamlined
  `edge_cache` / `outbound_http` JNI crossings alongside `M-01` (zero-alloc REST routing)
  and `M-03` (Dubbo `tokio-demux` optimizations).
- **Measured paired A/B (`m05-cache-http-c8`, c=8, OpenJ9 21 `-XX:-UseJITServer`, 6 pairs, 0 errors):**
  **RPS +20.61%** PASS (`3,058 -> 3,694`, 95% CI `[+13.57%, +28.09%]`), **p90 -18.32%**,
  p99 **-0.63%** PASS, CPU/req **-16.89%** (`331.8 -> 276.1 us`), measure peak **-13.14 MiB**,
  post-idle anon `+0.50 MiB` PASS, OpenJ9 JIT **-157.6 KB (-12.3%)**.
- **Packaged 4-platform natives:** Synchronized `linux-x64`, `linux-arm64`, `macos-arm64`,
  and `windows-x64` binaries (GLIBC `2.17` floor, SHA-256 provenance verified).
