# Changelog

## [0.14.2] - 2026-12-13

- Aligned with `rust-java-rest` `4.14.2` and synchronized 4-platform native binaries from `rust-spring` `v4.14.2` (`ac5bf95`; GLIBC `2.17` floor, SHA-256 provenance verified), carrying startup-only Glowroot allocator trimming and hot-path counter inlining. Redis ABI `6` unchanged.

## [0.14.1] - 2026-12-13

- Aligned with `rust-java-rest` `4.14.1` and synchronized 4-platform native binaries from `rust-spring` `v4.14.1` (`25145a5`; GLIBC `2.17` floor, SHA-256 provenance verified), carrying periodic allocator page reclamation after Glowroot export cycles. Redis ABI `6` unchanged.

## [0.14.0] - 2026-12-13

- Replaced per-request async timeout wrappers with single-allocation `PendingFuture` instances and streamlined L1 versioned reader hot paths, paired with RESP2 pipelined async Redis read lanes, 32 KiB lock-free cluster routing, and wait-free deferred version lookups (OpenJ9 21 paired A/B `c=16`: RPS +49.75% PASS, p99 -56.52% / pooled -65.10% PASS, CPU/req -33.33%, measure peak -29.60 MiB PASS, post-idle anon -0.89 MiB PASS, OpenJ9 JIT -182.4 KB / -21.4%).
- Align with REST/platform `4.14.0`; packaged 4-platform native binaries synchronized from `rust-spring` `c2db915` (`Native Build #49112741454`; GLIBC `2.17` floor, SHA-256 provenance verified). Redis ABI `6` unchanged.
- [Upgrade notes](docs/RELEASE_NOTES_v0.14.0.md).

## [0.13.0] - 2026-12-12

- Wait-free `VersionedL1Cache` pins, cache-line padded state/stripes, cached native ABI version probe, and lock-free pending async completion slots (`M-05`; `m05-cache-http-c8`: RPS +20.61% PASS, p90 -18.32%, CPU/req -16.89%, measure peak -13.14 MiB, OpenJ9 JIT -157.6 KB / -12.3%).
- Align with REST/platform `4.13.0`; packaged 4-platform native binaries synchronized from `rust-spring` `d72c2ae` (`Native Build #49013996494`, `M-05`/`M-01`/`M-03`; GLIBC `2.17` floor, SHA-256 provenance verified). Redis ABI `6` unchanged (`K-001`).
- [Upgrade notes](docs/RELEASE_NOTES_v0.13.0.md).

## [0.12.0] - 2026-12-12

- Align with REST/platform `4.12.0` (`N-04` REST JIT/JSON improvements and `N-01` binary request envelope).
- Packaged 4-platform native binaries synchronized from `rust-spring` `7e37900` (`N-05`, `N-03`, `N-01`; GLIBC `2.17` floor, SHA-256 provenance verified). Redis ABI `6` unchanged.
- [Upgrade notes](docs/RELEASE_NOTES_v0.12.0.md).

## [0.11.0] - 2026-11-29

- Lock-free `VersionedL1Cache` hit path (`O-05`) and zero-allocation `L1VersionedJsonCacheReader` / `VersionedJsonCacheReader` lookup path (`O-11`), removing OpenJ9 `LongAdder` / `Striped64` JIT spikes (`faz3-cache-c16`: RPS +14.93% / median +12.31%, CPU/req -13.57%, steady RSS -1.01 MiB, lifetime peak -58.71 MiB).
- Align with REST/platform `4.11.0`; packaged 4-platform natives synchronized from `rust-spring` `38dbc92`. Redis ABI `6` unchanged.
- [Upgrade notes](docs/RELEASE_NOTES_v0.11.0.md).

## [0.10.0] - 2026-11-29

- Native snapshot transfer for L1-backed HTTP replies of at least 64 KiB is on by default
  (`reactor.cache.http.native-snapshot-enabled=false` turns it off).
- Snapshot batch is on by default (`reactor.cache.redis.snapshot-batch-enabled=false` turns it off).
- Align with REST/platform 4.10.1; packaged natives from rust-spring `171dce2`. Redis ABI 6 unchanged.
- [Upgrade notes](docs/RELEASE_NOTES_v0.10.0.md).

## [0.9.3] - 2026-11-24

- Synchronous versioned JSON reads reuse the key prefix for each snapshot. Redis keys and JNI ABI are unchanged.
- [Upgrade notes](docs/RELEASE_NOTES_v0.9.3.md).

## [0.9.2] - 2026-11-01

- Align with REST/platform 4.8.2 and the clean bounded-response native runtime.
- Keep Redis ABI 6, configuration and topology behavior unchanged.
- [Upgrade notes](docs/RELEASE_NOTES_v0.9.2.md).

## [0.9.1] - 2026-10-30

- Fix stale Linux ARM64/macOS ARM64 provenance sidecars using actual packaged
  binary hashes. Keep compile-only ARM qualification explicit.
- Verify packaged JARs, not only source resources. Reject mismatched sidecars.
- Align REST/platform to 4.8.1. No cache API, ABI or native binary changes.
- [Upgrade notes](docs/RELEASE_NOTES_v0.9.1.md).

## [0.9.0] - 2026-10-29

See the [published release notes](docs/RELEASE_NOTES_v0.9.0.md).
