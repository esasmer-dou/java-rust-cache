# 0.12.0: Aligned with REST 4.12.0 & Updated 4-Platform Native Runtime

[English](RELEASE_NOTES_v0.12.0.md) | [Turkish](RELEASE_NOTES_v0.12.0.tr.md)

## Upgrade

Update the Maven dependency to `com.reactor:java-rust-cache:0.12.0` and align with
REST/platform `4.12.0`. If you use the cache code generator, update its classifier dependency
to `0.12.0` as well. Packaged natives are synchronized from `rust-spring` `7e37900`;
Redis JNI ABI `6` is unchanged.

## What Changed

- **REST/platform alignment:** Aligned `java-rust-cache` with `rust-java-rest` `4.12.0`
  (including `N-04` REST JIT/JSON improvements and `N-01` binary request envelope).
- **Packaged 4-platform natives (`rust-spring` `7e37900`):** Synchronized `linux-x64`,
  `linux-arm64`, `macos-arm64`, and `windows-x64` native binaries (GLIBC `2.17` floor,
  SHA-256 provenance verified), carrying `N-05` (compact HTTP hot path & idle `malloc_trim`),
  `N-03` (zero-copy async `Bytes` & generational `PendingAsyncTable`), and `N-01` (8 KiB
  pinned worker input slab). Redis JNI ABI `6`, configuration, and cache topology behavior
  are unchanged.
