# Changelog

## 0.16.0 - 2026-12-17

Optimizes versioned L1 cache keys, sync Redis pooling, and direct snapshot commits while preserving Redis ABI 6.

- **Compact L1 Keys:** Halved off-heap ASCII key storage with word-wide compares, cutting L1 snapshot p90 by -21%.
- **Pooled Sync Arenas:** `rust-spring` 4.16.0 adds +5.04% snapshot RPS, -4.57 MiB steady RSS, and -21% sync p99.
- **Footprint & Alignment:** Cuts deferred-read table 345 KiB; aligns with `rust-java-rest` 4.16.0 and Dubbo 0.16.0.

## 0.15.0 - 2026-12-16

`java-rust-cache` 0.15.0 boosts async Redis HTTP completion speed and large-payload L1 snapshot efficiency on ABI 6.

- **Lock-Free Completions:** Removed completion lock contention on async Redis HTTP (+11.8% RPS, -7.4% CPU/req, -8.3% p50).
- **Fast Large Snapshots:** Removed duplicate heap copies on large L1 replies (+7.3% RPS, -11.7% p50, -0.56 MiB RSS).
- **Runtime & Alignment:** Bundles `rust-spring` 4.15.0 (4 targets); aligns with REST 4.15.0 and Dubbo 0.15.0.

## 0.14.2 - 2026-12-13

`java-rust-cache` 0.14.2 syncs bundled native binaries with `rust-spring` 4.14.2 and aligns ecosystem dependencies.

- **Native Runtime Sync:** Ships Linux, macOS, and Windows binaries with startup Glowroot trim and faster counters.
- **Ecosystem Alignment:** Aligns with REST 4.14.2, Dubbo 0.14.2, Spring Dubbo 0.13.0, agent 0.8.0 (Redis ABI 6).

## 0.14.1 - 2026-12-13

`java-rust-cache` 0.14.1 is a patch release updating all four native binaries to `rust-spring` 4.14.1 alongside REST 4.14.1.

- **Native Binary Refresh:** Updates Linux, macOS, and Windows binaries with smaller Glowroot exporter footprints.
- **Ecosystem Alignment:** Aligns with `rust-java-rest` 4.14.1, `java-rust-dubbo` 0.14.1, agent 0.8.0 (Redis ABI 6).

## 0.14.0 - 2026-12-13

`java-rust-cache` 0.14.0 adds pipelined async Redis read lanes and single-allocation futures aligned with REST 4.14.0.

- **Pipelined Async Reads:** Uses single-allocation futures, lock-free routing, and wait-free version lookups.
- **Throughput & Memory:** Boosts async RPS +49.8%, cuts p99 -56.5%, CPU/req -33.3%, peak RAM -29.6 MiB, JIT -21.4%.
- **Release Compatibility:** Pair with `rust-java-rest` 4.14.0 across Linux/macOS/Windows; Redis JNI ABI 6 unchanged.

## 0.13.0 - 2026-12-12

`java-rust-cache` 0.13.0 introduces wait-free L1 snapshot pinning and lock-free Redis fast paths aligned with REST 4.13.0.

- **Wait-Free Caching:** Adds wait-free L1 pinning, padded stripe counters, lock-free slots, and async `GET` batching.
- **Benchmark Gains:** OpenJ9 21: +20.61% RPS (3,058->3,694), -18.32% p90, -16.89% CPU/req, -13.14 MiB peak RAM.
- **Platform Compatibility:** Pair `com.reactor:java-rust-cache:0.13.0` with REST 4.13.0 (4 targets); Redis ABI 6 unchanged.

## 0.12.0 - 2026-12-12

`java-rust-cache` 0.12.0 aligns with REST 4.12.0 and ships a four-platform native runtime for zero-copy async transfers.

- **Platform Alignment:** Syncs with `rust-java-rest` 4.12.0, adding REST JIT/JSON refinements and binary framing.
- **Compact Native Runtime:** Updates native libs with a lean HTTP hot path, idle trim, and 8 KiB worker input buffers.
- **ABI Stability:** Use `com.reactor:java-rust-cache:0.12.0` with REST 4.12.0; Redis ABI 6 and topology unchanged.

## 0.11.0 - 2026-11-30

`java-rust-cache` 0.11.0 delivers lock-free versioned L1 hits and zero-allocation reader lookups with lower peak memory.

- **Zero-Allocation L1:** Removes `LongAdder` JIT overhead and key formatting in `VersionedJsonCacheReader` and L1.
- **OpenJ9 Benchmarks:** Delivers +14.93% mean RPS, -13.57% CPU/req, -1.01 MiB steady RSS, -58.71 MiB peak RAM.
- **Release Compatibility:** Pair `com.reactor:java-rust-cache:0.11.0` with REST 4.11.0 (4 targets); Redis ABI 6 unchanged.

## 0.10.0 - 2026-11-29

`java-rust-cache` 0.10.0 enables native L1 snapshot transfers and batched Redis snapshot commits by default.

- **Native Snapshot Default:** Enables `native-snapshot-enabled` by default (>=64 KiB replies), passing 64-conn 0.967x p99.
- **Batched Commits:** Enables `snapshot-batch-enabled` by default on standalone and Sentinel Redis with lease checks.
- **Platform Alignment:** Align `com.reactor:java-rust-cache:0.10.0` with REST 4.10.1; Redis JNI ABI 6 unchanged.

## 0.9.3 - 2026-11-24

`java-rust-cache` 0.9.3 caches the Redis key prefix per snapshot version to speed up synchronous ID lookups.

- **Key Prefix Reuse:** `VersionedJsonCacheReader.getById` builds the key prefix once per version, keeping layout.
- **Latency & Memory:** On REST 4.9.0 (16 conn), detail reads gained +3.5% RPS, p99 47.4->46.5 ms, RSS 100.15->91.60.
- **Release Compatibility:** Update `java-rust-cache:0.9.3`; REST, TTLs, native binaries, and Redis ABI 6 unchanged.

## 0.9.2 - 2026-11-01

`java-rust-cache` 0.9.2 aligns with REST 4.8.2 and trims JNI buffer reallocations and Java header map allocations.

- **Response Lifecycle:** Bounded size hints curb JNI buffer growth; untouched JSON headers skip Java map allocations.
- **Benchmark Validation:** 16- and 64-connection detail/segment runs passed RPS, p99, and RSS gates with zero errors.
- **Release Compatibility:** Pair `java-rust-cache:0.9.2` with REST 4.8.2; Redis ABI 6, TTL, and topology unchanged.

## 0.9.1 - 2026-10-30

`java-rust-cache` 0.9.1 is a packaging patch regenerating native manifests to fix Linux and macOS ARM64 hash mismatches.

- **ARM64 Packaging Fix:** Regenerates sidecar manifests from packaged binaries and adds a JAR verification gate.
- **Unchanged Binaries:** All four native runtime binaries remain byte-identical with no native rebuild required.
- **Release Compatibility:** Pair with REST 4.8.1 (samples 0.8.1, model 0.5.1, utility 0.5.1); Redis ABI 6 unchanged.

## 0.9.0 - 2026-10-29

`java-rust-cache` 0.9.0 adds opt-in versioned L1 reads and owned JSON responses to cut Redis lookups and heap copies.

- **Opt-In L1 Cache:** Adds opt-in L1 caching and owned JSON paths while keeping fencing, locks, and role splits.
- **Ecosystem Alignment:** Coordinates with REST 4.8.0, Dubbo 0.9.0, Spring Dubbo 0.8.0, agent 0.7.1, model 0.5.0.
- **ABI Compatibility:** Rebuild with bundled native runtime; REST 29, Dubbo 7, Spring Dubbo 3, Redis 6, Glowroot 6 kept.

## 0.8.1 - 2026-10-20

`java-rust-cache` 0.8.1 refreshes the native runtime to fix telemetry exporter cleanup on rapid start/close cycles.

- **Exporter Ownership Fix:** Canceling telemetry before first run now releases the exporter claim so next startups work.
- **Unchanged Cache APIs:** Redis commands, access modes, TTLs, fencing, Java APIs, and pool defaults remain unchanged.
- **Release Compatibility:** Align with REST 4.7.1 across 4-platform native runtimes; Redis 6 and Glowroot 6 unchanged.

## 0.8.0 - 2026-10-19

`java-rust-cache` 0.8.0 adds snapshot freshness controls, `Utf8JsonWriter`, and lower RESP fragmentation with REST 4.7.0.

- **Freshness & Errors:** `CacheFreshness` checks age with zero extra Redis cmds; problem adapter maps 404 vs 503.
- **Lean I/O Paths:** `Utf8JsonWriter` and RESP buffering boosted Linux RPS/p99 and cut writer RSS to 91.38 MiB.
- **Release Compatibility:** Pair with REST 4.7.0 (`rust-java-jdbc:4.7.0` for writers); Redis ABI 6 unchanged.

## 0.7.7 - 2026-10-16

`java-rust-cache` 0.7.7 adds packaged Linux ARM64 and macOS ARM64 native support aligned with REST 4.6.3.

- **ARM64 Native Support:** Ships out-of-the-box Linux ARM64 and macOS ARM64 binaries alongside Windows/Linux x64.
- **Unchanged Semantics:** Preserves Redis key, TTL, lock, Cluster, and Sentinel contracts with zero added reflection.
- **Release Compatibility:** Validated on Java 21 with aligned annotation processors and ABI checks; Redis ABI is 6.

## 0.7.6 - 2026-08-21

`java-rust-cache` 0.7.6 aligns the standalone cache runtime with `rust-java-rest:4.6.0` and upgrades Glowroot ABI to 4.

- **Telemetry ABI Update:** Targets `rust-java-rest:4.6.0` for optional REST integration and advances Glowroot ABI to 4.
- **Unchanged Contracts:** Public cache APIs, Redis topology, projection contracts, TTLs, and locking remain unchanged.
- **ABI Compatibility:** Ships Windows/Linux binaries (REST 29, Dubbo 7, Redis 6, Glowroot 4); avoid older binaries.

## 0.7.5 - 2026-08-18

`java-rust-cache` 0.7.5 aligns the cache library and bundled native runtime with `rust-java-rest:4.5.5`.

- **Runtime Alignment:** Updates optional REST dependency and Windows/Linux native binaries to match `rust-java-rest:4.5.5`.
- **ABI Compatibility:** Preserves all cache APIs, Redis topology, locks, and ABIs (REST 29, Dubbo 7, Redis 6, Glowroot 3).

## 0.7.4 - 2026-08-14

`java-rust-cache` 0.7.4 syncs native binary provenance with `rust-java-rest:4.5.0` for co-deployed single-process apps.

- **Provenance Alignment:** Aligns optional REST dep and Windows/Linux binaries with 4.5.0 so provenance checks pass.
- **ABI Compatibility:** Keeps REST 29, Dubbo 7, Redis 6, Glowroot 3; do not mix 0.7.3 or 4.4.x native binaries.

## 0.7.3 - 2026-08-13

`java-rust-cache` 0.7.3 is a native provenance patch aligned with `rust-java-rest:4.4.1` for single-process deployments.

- **Verified Provenance:** Syncs Windows and Linux binaries with verified hashes, ABI metadata, and revisions from 4.4.1.
- **Release Compatibility:** Preserves Standalone/Sentinel/Cluster, locks, and APIs; pair `0.7.3` with REST 4.4.1.

## 0.7.2 - 2026-08-13

`java-rust-cache` 0.7.2 aligns with `rust-java-rest:4.4.0` and adds optional native Redis timing for Glowroot micro telemetry.

- **Micro Telemetry:** Feeds native Redis timing aggregates into the bounded Glowroot plane when enabled by host.
- **ABI Compatibility:** Cache behavior unchanged; ships binaries for REST 28, Dubbo 7, Redis 6, and Glowroot 1.

## 0.7.1 - 2026-08-11

`java-rust-cache` 0.7.1 aligns the Redis JNI library and packaged native binaries with `rust-java-rest:4.3.0`.

- **Native Alignment:** Rebuilds Windows and Linux binaries with refreshed SHA-256 provenance from the aligned source.
- **ABI Stability:** Preserves all cache APIs, Sentinel/Cluster, locks, TTLs, and REST 26, Dubbo 7, Redis 6 ABIs.

## 0.7.0 - 2026-08-10

`java-rust-cache` 0.7.0 aligns with `rust-java-rest:4.2.0` (REST ABI 26) and isolates build-time codegen from runtime JARs.

- **Runtime Isolation:** Keeps `codegen` out of runtime JARs; single-role starters omit disabled transport planes.
- **Native Provenance:** Rebuilt binaries record REST 26, Dubbo 7, Redis 6 ABIs; do not reuse REST ABI 24 binaries.

## 0.6.0 - 2026-08-03

`java-rust-cache` 0.6.0 simplifies reader/writer setup with declarative annotations while keeping Redis I/O in Rust.

- **Declarative Readers:** Adds `@EnableRustCache`, `@GenerateProjectionReader`, and projection read bindings.
- **Build Validation:** Validates generic contracts, blank prefixes, and bad signatures in the build-only `codegen` JAR.
- **Writer Lifecycle:** Adds `ProjectionWriterApplication.runCache`; pairs with `rust-java-rest:4.1.0` on Redis ABI 6.

## 0.5.0 - 2026-07-17

`java-rust-cache` 0.5.0 cuts boilerplate and splits reader and writer contracts while keeping Redis I/O in Rust.

- **Role-Split APIs:** Separates `VersionedJsonCacheReader` and `VersionedJsonCacheWriter` for single-role apps.
- **Codegen & Responses:** Adds projection codegen in `codegen` JAR plus `CacheResponses` and `CacheResponsePolicy`.
- **API Cleanup:** Replaces `RustCache.versionedJson` shortcuts; aligns with `rust-java-rest:4.0.0` on Redis ABI 6.

## 0.4.1 - 2026-07-16

`java-rust-cache` 0.4.1 refreshes packaged native libraries for single-process apps running Redis cache and Dubbo together.

- **Native Binary Refresh:** Rebuilt Windows/Linux x64 binaries with checks blocking stale Dubbo ABI 6 publication.
- **Release Compatibility:** Cache APIs unchanged; pair with REST 3.4.1 and Dubbo 0.4.1 (REST 24, Dubbo 7, Redis 6).

## 0.4.0 - 2026-07-16

`java-rust-cache` 0.4.0 adds `read-only`, `write-only`, and `read-write` access modes to skip unused native Redis planes.

- **Role-Scoped Allocation:** `RedisAccessMode` (`reactor.cache.redis.access-mode`) omits unused read or write pools/state.
- **Fail-Fast Boundary:** Rejects disallowed ops in Java before JNI; defaults `read-write`, pairs REST 3.4.0 (ABI 6).

## 0.3.1 - 2026-07-15

`java-rust-cache` 0.3.1 simplifies projection-writer startup while keeping business logic and bounded scheduling explicit.

- **Terminal Launchers:** Adds `ProjectionWriterApplication.run` and `start`, exposing `CacheProperties` via `ModuleContext`.
- **Config & Compatibility:** Adds scheduler/timeout/thread properties and typed defaults; keeps Redis ABI 5 unchanged.

## 0.3.0 - 2026-07-15

`java-rust-cache` 0.3.0 adds a declarative projection runtime and lower-copy async reads with Redis I/O in Rust.

- **Projection Runtime:** Adds `CacheProperties`, `ProjectionWriterApplication`, `VersionedJsonProjectionMaterializer`.
- **Zero-Copy & Topology:** Adds native response handles, async GET, and hardened Sentinel/Cluster redirect and fencing.
- **ABI Update:** Advances Redis native ABI to 5 (use packaged DLL/SO); existing `RustCache` and locks stay valid.

## 0.2.4 - 2026-07-04

`java-rust-cache` v0.2.4 is an incremental maintenance release following v0.2.3 on the v0.2.x line.

- **Release Scope:** Advances the v0.2.x line from v0.2.3 to v0.2.4 (compare v0.2.3...v0.2.4 on GitHub).
- **ABI Compatibility:** No breaking API, configuration, or native ABI changes are introduced in this release.

## 0.2.3 - 2026-07-04

`java-rust-cache` v0.2.3 is an incremental maintenance release following v0.2.2 on the v0.2.x line.

- **Release Scope:** Advances the v0.2.x line from v0.2.2 to v0.2.3 (compare v0.2.2...v0.2.3 on GitHub).
- **ABI Compatibility:** No breaking API, configuration, or native ABI changes are introduced in this release.

## 0.2.2 - 2026-07-04

`java-rust-cache` v0.2.2 is an incremental maintenance release following v0.2.1 on the v0.2.x line.

- **Release Scope:** Advances the v0.2.x line from v0.2.1 to v0.2.2 (compare v0.2.1...v0.2.2 on GitHub).
- **ABI Compatibility:** No breaking API, configuration, or native ABI changes are introduced in this release.

## 0.2.1 - 2026-07-02

`java-rust-cache` v0.2.1 is an incremental maintenance release following v0.2.0 on the v0.2.x line.

- **Release Scope:** Advances the v0.2.x line from v0.2.0 to v0.2.1 (compare v0.2.0...v0.2.1 on GitHub).
- **ABI Compatibility:** No breaking API, configuration, or native ABI changes are introduced in this release.

## 0.2.0 - 2026-07-02

`java-rust-cache` v0.2.0 advances the `java-rust-cache` line following the initial v0.1.0 release.

- **Release Scope:** Consolidates updates between v0.1.0 and v0.2.0 (compare v0.1.0...v0.2.0 on GitHub).
- **ABI Compatibility:** No breaking API, configuration, or native ABI changes are introduced in this release.

## 0.1.0 - 2026-07-01

`java-rust-cache` 0.1.0 is the initial stable Rust-JNI Redis cache library without Jedis, Lettuce, Netty, or reflection.

- **Core Cache APIs:** Provides `versionedJsonReader`, `versionedJsonWriter`, and a Redis lock helper via Rust JNI TCP.
- **Packaged Native Loading:** Bundles Windows/Linux x64 binaries, reusing `rust-java-rest` or extracting to native dir.
- **Scope & Validation:** Passed soak and reconnect checks; targets standalone Redis or K8s DNS (no TLS/Cluster).
