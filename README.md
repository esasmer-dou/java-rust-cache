# java-rust-cache

[English](README.md) | [Turkish](README.tr.md)

## 0.9.3: Faster Lookup by ID

Use cache 0.9.3 with REST/platform 4.8.2 or 4.9.0. ID lookups reuse the snapshot's
key prefix. Existing keys, data and settings stay unchanged. The native buffer-lifecycle
fixes and shared HTTP reply helper are included. Projection APIs, Redis topologies
and defaults stay unchanged. [Upgrade details](docs/RELEASE_NOTES_v0.9.3.md).

## Start With 0.9.3

Opt-in versioned L1 reads and owned JSON responses reduce repeated Redis reads and avoid Java payload arrays on supported paths. Snapshot fencing, projection locks and reader/writer separation remain intact. Native extraction uses a bounded buffer under the configured home directory.

[Usage guide](docs/versioned-l1.md) · [Release notes](docs/RELEASE_NOTES_v0.9.3.md)

New usage guide: [Explicit, bounded operations](docs/functional-operations.md).

Native package compatibility: [Native availability and startup compatibility](docs/native-availability.md).

Usage guide: [Opt-in versioned L1](docs/versioned-l1.md). These APIs
are opt-in in `0.9.0`; existing readers remain unchanged.

Optional REST integration: [Public GET native edge policies](https://github.com/esasmer-dou/rust-java-rest/blob/master/NATIVE_EDGE.md).
It requires an explicitly small read client and never bypasses Java guards implicitly.

With `0.9.0`, register public policies with
`@EnableRustCache(publicEdgePolicies = PublicCatalogHandler.class,
publicEdgeEnabledProperty = "sample.public.edge.enabled")`. Installation is generated,
not reflected. The property is startup-only and false when unset. Existing annotations
without this opt-in generate the previous startup path. See the
[separate public catalog sample](https://github.com/esasmer-dou/rest-sample-cache-reader/blob/master/docs/public-edge.md).
These annotation options require version `0.9.0`.

[![Version](https://img.shields.io/badge/version-0.9.3-blue.svg)](https://github.com/esasmer-dou/java-rust-cache/releases/tag/v0.9.3)
[![REST line](https://img.shields.io/badge/rust--java--rest-4.8.2-green.svg)](https://github.com/esasmer-dou/rust-java-rest/releases/tag/v4.8.2)

Minimal Redis cache client for `rust-java-rest`.

This project intentionally does **not** use Jedis, Lettuce, Spring Data Redis, Netty, runtime reflection, or generic object serialization. Java owns the business decision; Rust owns Redis TCP I/O and RESP encoding/decoding through the existing `rust_hyper` native library.

The JAR includes Windows x64, Linux x64, Linux ARM64 and macOS ARM64 native binaries. If `rust-java-rest` is already on the classpath, `java-rust-cache` reuses its native bridge; otherwise it extracts and loads its own packaged `rust_hyper` binary. A manual `java.library.path` is only needed for custom native builds.

## Five-Minute Decision

| Process | Access mode | Recommended API |
| --- | --- | --- |
| REST API reading prepared JSON | `read-only` | Generated projection reader and native response handle |
| Scheduled DB-to-Redis materializer | `write-only` | Projection writer and fenced snapshot publish |
| Administrative tool that truly reads and writes | `read-write` | Explicit `RustCache` operations |

Use separate reader and writer processes for the normal CQRS shape. `read-only` does not create the
native write plane. `write-only` does not create the native read plane. This removes unused pools
instead of merely disabling methods in Java.

For business code, prefer versioned snapshots and declarative projections over manually composing
Redis keys. Java decides what data is published. Rust owns RESP, connections, topology routing, and
bounded I/O.

Cluster routing requires Redis native ABI `2`; Sentinel master refresh requires ABI `3`; fenced
snapshot publish requires ABI `4`; async GET and native JSON response handles require ABI `5`;
role-specific native transport planes require ABI `6`. If
the same application also uses `rust-java-rest`, use the current aligned line,
`rust-java-rest:4.8.2` or newer within ABI `29`, so the framework native bridge and cache library use the same
binary contract. The packaged provenance manifest records REST ABI `29`, Dubbo ABI `7`, Redis ABI
`6`, Glowroot ABI `6`, the full source revision, and platform SHA-256 hashes. Startup rejects a
stale or mismatched binary.

By default, packaged native binaries are extracted under:

```text
${user.home}/.java-rust-cache/native/<binary-sha256-prefix>/
```

In `0.9.0`, when cache loads its own packaged binary, it streams the resource
through a fixed 16 KiB buffer into a staging file under this home-based or configured extraction
root. The file is verified before placement in the hash-named directory. A matching cached binary
is reused, and staging files are cleaned up. Resources larger than 64 MiB are rejected.

This extraction path does not use `java.io.tmpdir` or hold the entire binary in a Java `byte[]`.
Configuration names and native ABIs are unchanged. Bounded extraction buffers are not a claim of
a measured RSS reduction.

You can override this location with `reactor.cache.native.extract-dir` or `REACTOR_CACHE_NATIVE_EXTRACT_DIR`. In Kubernetes, point it to a writable application-owned directory or an `emptyDir` mount:

```yaml
env:
  - name: REACTOR_CACHE_NATIVE_EXTRACT_DIR
    value: /app/.java-rust-cache/native
```

Do not extract into the application classpath or inside the JAR. Those locations should be treated as read-only runtime artifacts.

## Start Here

| Your application | Start with | Why |
| --- | --- | --- |
| REST API reads prepared JSON | `rust-java-starter-cache-reader` and `read-only` | No writer pool or scheduler is created. |
| Scheduled process publishes DB read models | `rust-java-starter-cache-writer` and `write-only` | No REST server or Redis read pool is created. |
| Tool genuinely reads and writes Redis | Direct `java-rust-cache` and `read-write` | Both planes are explicit and bounded. |

If you are building the normal reader/writer architecture, start from the
[`rest-sample-cache-reader`](https://github.com/esasmer-dou/rest-sample-cache-reader) and
[`rest-sample-cache-writer`](https://github.com/esasmer-dou/rest-sample-cache-writer) projects.

## Contents

- [Five-minute decision](#five-minute-decision)
- [Supported scope](#first-scope)
- [Quick start](#usage)
- [Versioned snapshots](#versioned-json-snapshot-api)
- [Declarative projections](#declarative-projection-settings)
- [Configuration](#configuration)
- [Standalone, Sentinel, and Cluster](#topology-recipes)

## Data Flow

```mermaid
flowchart LR
    DB["Database"] --> W["Java materializer"]
    W -->|"bounded native write"| R["Redis"]
    R -->|"bounded native read"| C["Java cache reader"]
    C --> H["Rust HTTP response"]
```

Java owns cache policy, projection names, TTL decisions, and business mapping. Rust owns RESP,
connections, topology refresh, bounded in-flight work, and native response handles. The library does
not decide what business data should be cached.

Container image note: the packaged Linux binary is built on a manylinux2014/glibc 2.17 baseline. It is intended to run on common glibc-based images including CentOS 7+, CentOS 8, UBI 8/9, Ubuntu/Jammy, and Semeru/OpenJ9 images. If you replace the packaged native binary with a custom build, build it on the oldest Linux base your platform supports.

## First Scope

- Redis standalone for local/dev or explicitly accepted single-node deployments.
- Redis Sentinel for master discovery and failover.
- Redis Cluster for slot-based routing, `MOVED`/`ASK` redirect handling, and node-level connection pools.
- RESP2 only.
- `GET`, `MGET`, `SET`, `SET NX`, `DEL`, `EXISTS`, `INCR`, `PEXPIRE`, `PTTL`.
- Separate read/write connection pools.
- Separate read/write max-in-flight limits.
- Bounded response size.

Pub/Sub, Streams, user-defined Lua/Functions, TLS, and generic `Object` cache APIs remain intentionally outside this library. `increment(key, ttlMillis)` uses one fixed internal Redis script so the counter and expiry are applied atomically.

Production rule: do not run critical services against a single standalone Redis unless the business explicitly accepts cache outage. Use Sentinel when you need one writable primary with failover. Use Cluster when you need horizontal Redis scaling and slot distribution.

## Usage

Maven dependency:

```xml
<dependency>
  <groupId>com.reactor</groupId>
  <artifactId>java-rust-cache</artifactId>
  <version>0.9.3</version>
</dependency>
```

### Native Platform Selection

The loader chooses the resource from the operating system and CPU architecture:

| Platform | Cache resource |
| --- | --- |
| Windows x64 | `native/windows-x64/rust_hyper-windows-x64.dll` |
| Linux x64 | `native/linux-x64/librust_hyper-linux-x64.so` |
| macOS ARM64 | `native/macos-arm64/librust_hyper-macos-arm64.dylib` |
| Linux ARM64 | `native/linux-arm64/librust_hyper-linux-arm64.so` |

### GitHub Packages Access

`java-rust-cache` is published through GitHub Packages. Maven must authenticate before it can download the package; this is GitHub Packages' normal access model.

Add the package repository to the consuming project's `pom.xml`:

```xml
<repositories>
  <repository>
    <id>github</id>
    <url>https://maven.pkg.github.com/esasmer-dou/java-rust-cache</url>
  </repository>
</repositories>
```

Then add a GitHub token with `read:packages` permission to your Maven `settings.xml`:

```xml
<servers>
  <server>
    <id>github</id>
    <username>YOUR_GITHUB_USERNAME</username>
    <password>${env.GITHUB_PACKAGES_TOKEN}</password>
  </server>
</servers>
```

Set the token before running Maven:

```powershell
$env:GITHUB_PACKAGES_TOKEN="YOUR_TOKEN_WITH_READ_PACKAGES"
mvn -q dependency:get "-Dartifact=com.reactor:java-rust-cache:0.9.3"
```

If Maven returns `401 Unauthorized`, first check that the token has `read:packages`, the environment variable is visible to the shell, and the `<server><id>` value matches the repository id in `pom.xml`.

```java
import com.reactor.rust.cache.core.RustCache;
import com.reactor.rust.cache.core.RustCaches;

try (RustCache cache = RustCaches.create()) {
    byte[] cached = cache.reader().getBytes("customer:1001");
    if (cached != null) {
        return;
    }

    byte[] payload = "{\"id\":1001}".getBytes(StandardCharsets.UTF_8);
    cache.writer().setBytes("customer:1001", payload, 60_000);
}
```

## Versioned JSON Snapshot API

In the source checkout, each lock acquisition has a different bounded owner token.
A 128-bit random JVM prefix is generated once. An atomic sequence identifies
each acquisition. Refresh tasks do not share a random-generator lock on every run.
Redis still checks the exact owner before renewing or releasing a lease.
TTL expiry, fencing and the multi-replica locking contract are unchanged.
Do not checkpoint an active writer with live database/Redis connections or leases;
start those resources and refresh jobs after restore.

In `0.9.0`, protected jobs with a lock TTL of at least 300 ms
share one renewal task per lock manager. A short snapshot no longer creates and
cancels its own timer. Shorter leases keep their existing per-lock schedule.
Long jobs still renew their lease; publication still checks ownership and the
fencing token. The existing renewal thread is reused. No new property, worker,
SQL cache or cross-job lock retention is added. You keep the same refresh API.
This change does not remove the Redis calls required for safe publication.
The shared timer only renews a lease after that lease's own renewal deadline.
A tick immediately after acquisition does not issue another Redis call or delay
the snapshot commit. Long-running jobs retain TTL renewal and fenced publication.

The source checkout also releases the renewal worker after 30 seconds with no
scheduled renewal work. An open manual `tryAcquire` handle does not keep this
worker alive. The next protected job starts it again. While a protected job is
active, its renewal deadline remains scheduled, even for a long TTL. Closing the
cache shuts down the worker. You do not need another property or executor.
This removes an idle thread; it does not promise an exact RSS reduction or change
Redis lock expiry. `tryAcquire` alone still does not enable automatic renewal.

Native renewal supports only fenced snapshot-batch jobs on standalone Redis,
including `refreshSnapshotWithLock` / `runSnapshotChecked`, with a lock TTL of
300 ms through 24 hours. It requires the existing native Redis async runtime to
have started through normal async reads; it never starts another runtime or
falls back automatically. Keep the default for synchronous/write-only writers;
do not add synthetic reads to warm it up. A cold runtime, missing extension,
unsupported topology/task or invalid TTL fails before the business callback.
Manual `tryAcquire` still does not start automatic renewal.

The process-wide registry allows at most 128 leases, 64 KiB of retained identity
capacity in total, and 2 KiB of combined key/owner capacity per lease. These are
not RSS limits. Renewal uses the existing write connection/in-flight budgets,
without a reserved connection or Java timer. Capacity, I/O or ownership failure
makes the lease terminally lost; it does not retry or replay the business job.
Commit/release waits for renewal cancellation to drain. Final commit still checks
ownership and fencing; an unacknowledged drain is not a successful commit.

Stop job admission and drain the Java scheduler before closing locks/cache and
their dependencies. Keep callback resources open if scheduler drain times out.
Native async completion callbacks run inline on the single Redis worker: keep
them nonblocking. With renewal extension version 2 (Redis ABI remains 6),
synchronous native renewal start/stop, lease commit/close and cache/manager close
are rejected from that runtime before control state changes. The client, lease
handle and pending operations remain available for the external owner to retry
on an application/shutdown thread. No executor is created or selected implicitly.
Other Tokio runtimes are not rejected by this identity guard. One lease stop
on an external thread has a 5-second drain deadline; native client close shares
one such deadline across its leases, but Java manager close visits leases
individually, so total shutdown is not guaranteed to finish in 5 seconds.
The native Redis runtime remains process-wide after idle/client close; the
30-second Java-worker retirement above does not retire that runtime.

Version `0.9.0` added a native snapshot-batch capability; from `0.10.0` it is
on by default (paired reader measurement under live writers, 2026-11-29: no
regression). Turn it off with `reactor.cache.redis.snapshot-batch-enabled=false` or
`REACTOR_CACHE_REDIS_SNAPSHOT_BATCH_ENABLED=false`.
`refreshSnapshotWithLock` and generated projection materializers use it when
available on standalone/Sentinel. A small refresh uses two write calls instead
of separate lock, fence, data, pointer and unlock calls. Final commit checks both
remote lease ownership and the fencing token. Exact integer comparison also
works beyond the precision of a Lua floating-point number. Partial batches never
move the current pointer before their writes succeed. Batches remain bounded.
Cluster and older ABI-compatible binaries retain the existing implementation;
the extension does not change Redis ABI 6 or existing JNI signatures. Use the
coordinated new native artifact to enable it. This is not a claim about an older
published package or a universal latency guarantee.

In the current source checkout, the owned snapshot batch has a 1 MiB byte budget.
The budget counts retained key and payload capacity, plus 64 bytes per record.
The record-count limit can flush a batch sooner. A `byte[]` record that cannot fit
is rejected before its payload is copied into Rust. A rejected record makes that
refresh fail, even if your callback catches the exception. The previous published
snapshot stays active, and the lease is released. Previously flushed data from an
unfinished version is not published and expires by its TTL.

In the current source checkout, a full owned batch is sent when it reaches its
record or byte limit. Only a partial final batch is written together with the
fenced pointer publication. For example, 128 small records with `batchSize=64`
need four write calls: acquire the lease, send two full batches, then publish
the pointer. This count assumes standalone Redis with warm scripts and no
renewal or transport failure. Neither the record nor the byte limit grows.

Earlier batches may write versioned keys before publication. The current-version
pointer changes only after the fenced commit succeeds. Readers should use the
published snapshot, never an unfinished version. If the producer fails, pending
data is discarded; already written, unpublished keys expire by their TTL.
An ambiguous write failure is not replayed. This change requires a native binary
built from the current sources; it does not change an already published package.

This is not a 1 MiB allocation per call or a process-wide RSS limit. Java input,
temporary encoding, Redis transport and concurrent refreshes have separate memory
costs. Use smaller records or separate projections when one record exceeds the
budget. The default path, Java API and Redis ABI 6 remain unchanged. This guard
requires a native binary built from the updated source; it is not yet a new release.

The current source also avoids a temporary heap allocation for each successful
Redis `SET` acknowledgement. Snapshot keys reserve their final byte capacity
before writing. No new property or Java API is needed. Error replies, total reply
byte limits and the no-replay rule are unchanged. These are internal allocation
reductions, not a guaranteed reduction in application RSS.

Use this path when one writer process precomputes JSON and one or more REST pods read it without rebuilding DTO graphs.

For L1-backed HTTP replies, `CacheResponses.reply(...)` transfers large snapshots
natively by default from `0.10.0` (paired measurement 2026-11-29, 82 KB replies at
64 connections: RPS 0.996, p99 0.967, memory unchanged). Bodies smaller than
`reactor.cache.http.native-snapshot-min-bytes=65536` keep the managed direct-buffer
copy path; this guard avoids extra handle/JNI lifecycle work for small bodies.
Set `reactor.cache.http.native-snapshot-enabled=false` at startup to keep the copy
path for every reply. Match the L1 entry-size budget to the payload. Java business
logic, error policies and the HTTP payload do not change.

An active transferred response keeps its L1 slot and response-byte budget until
the last transport reference is released. Expiry or a reader refresh must not
overwrite those bytes. Do not close the transferred snapshot yourself. The
current native source holds the snapshot and budget in one owner instead of two
nested owners. This removes one native owner allocation per transferred response;
it does not promise a specific RSS reduction or change the copy-path default.
Use a matching native build to receive this internal improvement.
If the client disconnects while a synchronous Java handler is finishing, the
undelivered result releases its native handle and buffer. This also covers a
result already queued for an HTTP request that has been cancelled. No timer or
extra worker is needed for this cleanup.

```java
try (RustCache cache = RustCaches.create()) {
    var reader = cache.versionedJsonReader(
            "crm.customer",
            500 // cache current snapshot version in the reader for 500 ms
    );

    var result = reader.getById(1001);
    if (result.hit()) {
        byte[] json = result.bytes();
        // In rust-java-rest handlers, return RawResponse.json(json).
    }
}
```

Writer process:

```java
try (RustCache cache = RustCaches.create()) {
    var writer = cache.versionedJsonWriter(
            "crm.customer",
            128 // write Redis keys in batches of 128
    );

    writer.refreshSnapshotWithLock("crm.customer.refresh", 300_000, 600_000, snapshot -> {
        snapshot.putById(1001, "{\"id\":1001}".getBytes(StandardCharsets.UTF_8));
        snapshot.putIndex("customer-no", "CUST-1001", "{\"id\":1001}".getBytes(StandardCharsets.UTF_8));
    });
}
```

If you do not pass the two tuning values, the defaults are conservative:

| Setting | Default | What it controls |
| --- | ---: | --- |
| `versionCacheMillis` | `1000` | How long a reader keeps the `namespace:current` pointer in Java memory before checking Redis again. Lower it when you need faster publish visibility; raise it for very hot read endpoints. |
| `batchSize` | `256` | How many keys the writer sends per Redis batch. Valid range is `1..4096`. Lower it for memory-first pods; raise carefully if the writer is too slow and Redis latency is low. |

Key parts used by the versioned API are now delimiter-safe. `:` and non-ASCII/control bytes are percent-encoded, and each key part is capped at 256 UTF-8 bytes. Keep the same namespace in writer and reader; do not manually build these internal keys in application code.

## Package Layout

The public classes are grouped by responsibility:

| Package | Purpose |
| --- | --- |
| `com.reactor.rust.cache.core` | Main client, factory, and cache exception. |
| `com.reactor.rust.cache.config` | Runtime configuration and property/env binding. |
| `com.reactor.rust.cache.api` | Read/write contracts and cache read result model. |
| `com.reactor.rust.cache.lock` | Redis-backed bounded lock abstraction for scheduled writers. |
| `com.reactor.rust.cache.versioned` | Versioned JSON snapshot reader/writer API. |
| `com.reactor.rust.cache.projection` | Declarative projection settings for reader/writer samples: namespace, TTL, interval, and lock names. |
| `com.reactor.rust.cache.scheduler` | Projection refresh scheduler and result model for writer processes. |
| `com.reactor.rust.cache.json` | Small JSON writer base for explicit low-allocation JSON builders. |
| `com.reactor.rust.cache.jdbc` | Optional JDBC/Hikari helper classes for writer-side database reads. |
| `com.reactor.rust.cache.internal.nativebridge` | JNI bridge to the native Rust Redis data plane. Treat as internal. |

## Declarative Projection Settings

Use `com.reactor.rust.cache.projection` when one application writes several Redis projections and
another application reads the same projection list. The library resolves property overrides,
namespace names, writer intervals, lock names, and safe TTL values. Your application still owns the
business transformation.

Writer process example:

```java
public final class CacheWriterApplication {
    public static void main(String[] args) {
        ProjectionWriterApplication.runCache(
                "cache-writer.properties",
                "sample.writer",
                PostgresRepository::open,
                CustomerMaterializer::new);
    }
}
```

The first factory creates one managed business resource. The library closes it after the scheduler
and native cache stop. The second factory creates the refresher:

```java
final class CustomerMaterializer implements ProjectionRefreshScheduler.ProjectionRefresher {
    CustomerMaterializer(PostgresRepository repository, RustCache cache, CacheProperties properties) {
        // Keep SQL and JSON mapping explicit here.
    }
}
```

The four-argument launcher removes resource-lifecycle boilerplate. It does not use reflection and it
does not change the projection refresh hot path.

Reader process example for a REST application:

```java
@EnableRustCache
@ReactorApplication(scanBasePackages = "com.example.cache")
public final class CacheReaderApplication {
    public static void main(String[] args) {
        RestApplication.run(CacheReaderApplication.class, args);
    }
}

@GenerateProjectionReader(rootPrefix = "sample.cache.customer", restBean = true)
interface CustomerCacheReads {
    @ProjectionIdRead(projection = "detail")
    CacheReadResult customer(long id);

    @ProjectionIndexRead(projection = "segment", index = "segment")
    CacheReadResult bySegment(String segment);
}
```

`@EnableRustCache` generates one managed native cache bean. `@GenerateProjectionReader` creates the
bound reader implementation. Projection and index names are resolved once at startup.
### Nonblocking Projection Reads (Current Source)

Return `CompletionStage<CacheReadResult>` when a REST handler should not occupy a JNI
worker while Redis is responding. The generated reader uses the existing bounded
Rust Redis runtime. No additional Java executor is required.

```java
@GenerateProjectionReader(rootPrefix = "sample.cache.customer", restBean = true)
interface CustomerCacheReads {
    @ProjectionIdRead(projection = "detail")
    java.util.concurrent.CompletionStage<CacheReadResult> customer(long id);

    @ProjectionIndexRead(projection = "segment", index = "segment")
    java.util.concurrent.CompletionStage<CacheReadResult> bySegment(String segment);
}
```

Return the stage from the handler. Do not call `join()` or `get()`. Keep completion
callbacks short; blocking database calls and expensive JSON transformations do not
belong on the Redis completion thread. Native in-flight limits and timeouts still
apply. Errors complete the stage exceptionally; there is no blocking fallback.
Existing synchronous methods remain available. Bound readers also expose
`getByIdAsync`, `getMetaAsync` and bound-index `getAsync`.

This is an explicit API choice, not a profile default or a guaranteed speedup.
The one-CPU sample HTTP comparison failed the RPS, p99 and memory limits; its
default handlers remain synchronous. Async reads also allocate completion stages
and use a shared Java timeout timer to guard callback delivery. Redis I/O and
its deadline stay in the separate Rust runtime. Measure the complete HTTP path
under the same CPU and memory limits before switching a production route.

With optional L1, this result API returns a defensive byte-array copy. It does not
transfer a pinned snapshot across cancellation. Use the existing explicit snapshot
API when its ownership contract is needed. This source change is not part of the
published `0.9.2` package; use an aligned build containing the new generated reader.

The reader contract may inherit non-generic annotated methods from another interface. Default helper
methods are left untouched. Generic reader contracts, blank prefixes, and invalid generated class
names fail the build instead of falling back to runtime reflection.

Use the builder only for advanced scheduler customization. The simple launcher still owns shutdown,
startup rollback, loaded properties, bounded scheduler threads, and managed resources.

Reader example:

```java
List<CacheReaderProjectionSettings> projections =
        CacheReaderProjectionSettings.resolveAll(properties, "sample.cache.customer");

VersionedJsonProjectionReaders readers = VersionedJsonProjectionReaders.create(
        cache, projections, properties.getLong("sample.cache.customer.version-cache-ms"));

VersionedJsonProjectionReaders.BoundProjection details =
        readers.bind(CustomerProjection.DETAIL);
VersionedJsonProjectionReaders.BoundIndex customerNumber =
        details.bind(CustomerProjectionIndex.CUSTOMER_NO);

CacheReadResult customer = details.getById(customerId);
CacheReadResult byNumber = customerNumber.get("CUST-1001");
```

The shared enums implement `Supplier<String>`, so the model artifact does not depend on this cache
library. Bind projections and indexes once during startup. The bound objects call the selected native cache
reader directly, so request handling does not repeat the projection registry lookup.

For REST endpoints, keep cache readiness separate from a real business miss:

```java
return CacheResponses.json(
        customerService.find(customerId),
        CacheResponsePolicy.production("customer_not_found"));
```

This policy returns `404` when the snapshot exists but the customer does not. It returns `503` when
the writer has not published a snapshot yet. Pass a `CacheResponsePolicy` explicitly so miss and
readiness behavior remain visible in application code.

Use `CacheProperties` for classpath defaults, `reactor.config.file` overlays, environment variables,
and `-D` system properties. Implement `ProjectionPropertySource` yourself only when configuration
comes from a different source.

```java
public final class AppProperties implements ProjectionPropertySource {
    public String get(String key) { return requiredProperty(key); }
    public String getOptional(String key) { return optionalProperty(key); }
    public String getRuntimeOverride(String key) { return System.getProperty(key); }
    public String getFileOptional(String key) { return filePropertyOrNull(key); }
}
```

BEST: use projection settings to remove repeated config parsing. Keep the JSON shape, DB query, and
cache key business decisions explicit in your application code. ANTI-PATTERN: a generic reflection
mapper that guesses Redis keys from DTO class names.

### Shared HTTP Reply Policy

Use `CacheResponses.reply` with cache `0.9.3` and REST/platform `4.8.2` or `4.9.0`. Existing projection annotations
already support backend-selected `CacheReadValue` and explicit `CacheReadSnapshot`; no new annotation
or HTTP return type is needed in the reader contract:

```java
@GenerateProjectionReader(rootPrefix = "sample.cache.customer", restBean = true, allowL1 = true)
interface CustomerReads {
    @ProjectionIdRead(projection = "detail")
    CacheReadValue customer(long id);
}

// Handler body: transfer ownership, do not close a returned snapshot here.
return CacheResponses.reply(reads.customer(customerId), "customer_not_found", "cache_not_ready");
```

`reactor.cache.http.problem-details` is startup-selected and defaults to `false`. The three-argument
helper uses that policy: `false` preserves legacy JSON errors (`404` for both miss and not-ready/stale);
`true` selects common errors (`404` miss, `503` not-ready/stale, `X-Cache-Stale` on stale hits).
The explicit overload `reply(value, missCode, notReadyCode, commonErrors)` overrides this
policy for callers retaining an existing boolean switch; `true` selects common errors, not legacy JSON.
`sample.errors.common-contract` is an application key, not a core alias. Existing explicit
`CacheResponsePolicy.production(...)` still distinguishes a miss from readiness independently.

The generated ID/index/meta methods return Value/Snapshot ownership unchanged; they do not close or
materialize the body. Redis-selected Value reads retain the raw-result path. L1 hits write from the
off-heap slab to the response buffer without an intermediate Java payload `byte[]`. The managed
response retains its owner for buffer retry and releases it on success, exception or abort.
There is no reflection on this read path and no automatic caching of HTTP response bytes.
`allowL1=true` only permits configured L1: absent/zero max-entries remains Redis-only. A configured
slab consumes bounded per-process native memory; this helper adds no L1 defaults or new ABI.

#### Native Deferred HTTP Reads (Source Only)

The current source also supports `DeferredCacheRead` for generated ID and index
reads. This is separate from `CompletionStage<CacheReadResult>`. The Java handler
chooses the read and error policy. Rust resolves the snapshot version, waits for
the payload GET, and transfers its body to HTTP without a Java payload array or
Java completion callback. Neither Redis wait holds the JNI worker.

```java
// Generated reader contract:
@ProjectionIdRead(projection = "detail")
DeferredCacheRead customerDeferred(long id);

// Controller fields: build this policy once, not on every request.
private final CacheResponses.DeferredPolicy replies = CacheResponses.deferred(
        "customer_not_found", "cache_not_ready", false);

// Controller method body:
return replies.reply(reads.customerDeferred(customerId));
```

Use `com.reactor.rust.cache.api.DeferredCacheRead` in the reader contract.
These are fragments for the reader and controller, not one class. Keep your
existing error-policy selection instead of copying `false` blindly. The policy
registers reusable error bodies at startup. Each read is one-pass: pass it to
`reply` once, or close it if you abandon it before submission. A submitted body
belongs to the HTTP lifecycle; disconnect and timeout cleanup release it.
An L1 hit keeps its existing owned-value path. L1 is not enabled by this API.

Deferred and public async reads share the existing bounded connection pool and
in-flight limit. For an explicit-key read, if an idle single-node connection is
immediately available, JNI attempts one nonblocking GET write before returning. It never waits for a
pool permit, socket readiness or a Redis reply. A busy pool uses the existing
bounded async wait. Any remaining write, connection setup and response read
await inside the Rust HTTP future. An idle socket is registered with the current I/O driver only when its
runtime changes. Ordinary reuse on the same runtime needs no re-registration.
The hot read needs no actor queue, new task, Java callback or second socket pool.
RESP parsing is polled by the HTTP future;
this is not a separate CPU executor for large payloads. Response-size and byte
budgets still apply. Cancellation releases admission; an unfinished socket is
closed rather than returned to the pool. Only a fully consumed reply allows reuse.
Stopping HTTP does not close the pool used by other Redis callers. Its idle
sockets can move to the next HTTP runtime or the public async Redis runtime;
buffered, unread RESP bytes are rejected rather than discarded during a move.
Sentinel/Cluster keep their existing isolated-runtime path. Snapshot reads use
a lazily registered native plan. Each Redis client holds at most 256 distinct
plans; closing the client releases them. The existing version-cache interval
still controls metadata refresh. Concurrent refreshes share one operation.
As in a synchronous read, a snapshot selected at submission stays bound to that
read. Expiring the metadata lookup interval does not cancel an already sent GET
or close a healthy socket. Later lookups refresh the pointer. The data-age limit
is separate and is checked before and after the body read.
`invalidateVersionCache()` also invalidates the native plan, and an older
in-flight refresh cannot publish over that invalidation. Missing metadata is
not negatively cached. Freshness, stale-response policy, key escaping and error
bodies remain part of the read contract. Synchronous and public async APIs
keep their existing behavior.

This path requires aligned current cache, REST and native sources. It is not in
the published cache `0.9.2` package or its bundled native binary. Existing JNI
signatures and ABI numbers are unchanged; additional native exports are required.
Do not combine a newly compiled caller with an older SO/DLL. The sample keeps
its synchronous default while the equal-budget p99 gate remains open. There is
no automatic fallback or promise that async improves every workload.

## Writer-Side Boilerplate Helpers

`java-rust-cache` also includes small helper classes for cache processes. These helpers are
deliberately explicit:

- `CacheProperties` applies one predictable property precedence rule for reader and writer apps.
- `ProjectionWriterApplication` owns scheduler startup, run-once mode, shutdown hooks, startup
  rollback, and managed resource cleanup.
- `VersionedJsonProjectionMaterializer` maps explicit projection names to business writers and owns
  fenced lock execution.
- `VersionedJsonProjectionReaders` owns the named reader registry and controlled not-ready result.
- `BoundProjection` and `BoundIndex` resolve projection names once at startup and remove registry
  lookup from the request path.
- `ProjectionRefreshScheduler` schedules configured projections and handles run-once mode, Redis
  lock result logging, and TTL/config warnings.
- `JsonWriter` provides UTF-8 JSON escaping and primitive field helpers. Your domain writer still
  decides every JSON field.
- `JdbcRepository` centralizes connection/query/page/lifecycle boilerplate around a `DataSource`.
  For a grouped snapshot that usually exceeds the small-result probe, declare
  `GroupQuery.cursor(sql)` once in your repository. It runs one SELECT with bounded fetches,
  without a probe. `GroupQuery.bounded(sql, probeRows, orderBy)` retains the small-result path.
  Both enforce group/row limits and callback lifetime. Neither retries a consumed callback.
  Cursor transactions require cleanup; fewer SELECTs do not guarantee lower RSS or latency.
- `HikariDataSources` can create a Hikari pool from `sample.db.*`-style properties, but Hikari is an
  optional dependency. Reader-only services do not need to load it. Pool tuning keys have small
  built-in defaults, so a writer can start with only JDBC URL, driver, username and password.

Example:

```java
@GenerateProjectionRegistry(CustomerProjection.class)
final class CustomerMaterializer {
    private final VersionedJsonProjectionMaterializer materializer;

    CustomerMaterializer(RustCache cache, CacheProperties properties) {
        materializer = CustomerMaterializerProjectionRegistry.create(
                this, cache, properties, "sample.writer");
    }

    SnapshotResult writeDetail(ProjectionTarget target) { /* business mapping */ }
    SnapshotResult writeCampaign(ProjectionTarget target) { /* business mapping */ }
}
```

The generated registry validates every enum value at build time. It emits direct method references;
there is no runtime reflection or projection-name parsing on refresh.

Add the processor only to the build path:

```xml
<path>
  <groupId>com.reactor</groupId>
  <artifactId>java-rust-cache</artifactId>
  <version>0.9.3</version>
  <classifier>codegen</classifier>
</path>
```

The codegen JAR discovers its processors automatically. Do not copy processor class names into every
application POM. The release build verifies that processor classes and processor service metadata are
absent from the runtime JAR.

BEST: let the library own lifecycle boilerplate. Keep SQL, row mapping, JSON shape, and cache key
business decisions in your application.

## Configuration

### UTF-8 Writer Behavior

The byte-oriented JSON writer copies consecutive ordinary text as a range. It does
not build a temporary `String` or `char[]` for each field. Turkish characters,
surrogate pairs, quotes and control characters still use the UTF-8 and JSON escape
rules. Buffer size limits and reset behavior remain in force. This change requires
no new property, thread, cache or per-thread retained buffer. It does not enable
the separate optional SWAR writer. A lower encoding cost does not remove database,
Redis lock, publication or JVM compilation time from a refresh job.

For fixed JSON structure, a subclass can prepare `literal("{\"customer\":{")`
once in a `static final JsonLiteral` field and call `appendTo(out)`. Preparation
is limited to 16 KiB of encoded text. Use this only for trusted, fixed JSON
syntax. Keep application values on `JsonField.string(...)` or `quote(...)` so
quotes and user input are escaped. No property, worker or retained per-thread
buffer is needed.

When a cursor reveals the count only after encoding the rows, reserve its zero
with `out.reserveNonNegativeInt()`. After closing the JSON document, call
`out.toByteArrayWithNonNegativeInt(offset, count)`. This creates the caller-owned
result without first shifting the scratch array. It is not zero-copy; the final
`byte[]` and the existing output size limit remain. Existing append, backpatch
and `toByteArray()` APIs keep their behavior.

All keys can be provided as Java system properties, environment variables, or a `Properties` object.

| Property | Env | Default |
| --- | --- | --- |
| `reactor.cache.redis.topology` | `REACTOR_CACHE_REDIS_TOPOLOGY` | `standalone` |
| `reactor.cache.redis.access-mode` | `REACTOR_CACHE_REDIS_ACCESS_MODE` | `read-write` |
| `reactor.cache.redis.nodes` | `REACTOR_CACHE_REDIS_NODES` | empty |
| `reactor.cache.redis.sentinel.master-name` | `REACTOR_CACHE_REDIS_SENTINEL_MASTER_NAME` | empty |
| `reactor.cache.redis.sentinel.username` | `REACTOR_CACHE_REDIS_SENTINEL_USERNAME` | empty |
| `reactor.cache.redis.sentinel.password` | `REACTOR_CACHE_REDIS_SENTINEL_PASSWORD` | empty |
| `reactor.cache.redis.sentinel.master-check-ms` | `REACTOR_CACHE_REDIS_SENTINEL_MASTER_CHECK_MS` | `1000` |
| `reactor.cache.redis.cluster.max-redirects` | `REACTOR_CACHE_REDIS_CLUSTER_MAX_REDIRECTS` | `5` |
| `reactor.cache.redis.topology-refresh-ms` | `REACTOR_CACHE_REDIS_TOPOLOGY_REFRESH_MS` | `30000` |
| `reactor.cache.redis.host` | `REACTOR_CACHE_REDIS_HOST` | `127.0.0.1` |
| `reactor.cache.redis.port` | `REACTOR_CACHE_REDIS_PORT` | `6379` |
| `reactor.cache.redis.username` | `REACTOR_CACHE_REDIS_USERNAME` | empty |
| `reactor.cache.redis.password` | `REACTOR_CACHE_REDIS_PASSWORD` | empty |
| `reactor.cache.redis.database` | `REACTOR_CACHE_REDIS_DATABASE` | `0` |
| `reactor.cache.redis.connect-timeout-ms` | `REACTOR_CACHE_REDIS_CONNECT_TIMEOUT_MS` | `500` |
| `reactor.cache.redis.read-timeout-ms` | `REACTOR_CACHE_REDIS_READ_TIMEOUT_MS` | `500` |
| `reactor.cache.redis.write-timeout-ms` | `REACTOR_CACHE_REDIS_WRITE_TIMEOUT_MS` | `500` |
| `reactor.cache.redis.read-connections` | `REACTOR_CACHE_REDIS_READ_CONNECTIONS` | `4` |
| `reactor.cache.redis.write-connections` | `REACTOR_CACHE_REDIS_WRITE_CONNECTIONS` | `2` |
| `reactor.cache.redis.max-read-inflight` | `REACTOR_CACHE_REDIS_MAX_READ_INFLIGHT` | `128` |
| `reactor.cache.redis.max-write-inflight` | `REACTOR_CACHE_REDIS_MAX_WRITE_INFLIGHT` | `64` |
| `reactor.cache.redis.max-response-bytes` | `REACTOR_CACHE_REDIS_MAX_RESPONSE_BYTES` | `1048576` |
| `reactor.cache.native.extract-dir` | `REACTOR_CACHE_NATIVE_EXTRACT_DIR` | `${user.home}/.java-rust-cache/native` |

Choose the process role explicitly:

```properties
# REST cache reader: no native write pool and write calls fail before JNI.
reactor.cache.redis.access-mode=read-only

# Scheduled materializer: no native read pool and read calls fail before JNI.
# reactor.cache.redis.access-mode=write-only
```

Use `read-write` only when one process genuinely performs both roles. The access mode is fixed when
the native client is created; it is not promoted at runtime. Metrics expose
`read_capable_clients` and `write_capable_clients`, so a deployment check can prove that the unused
plane is absent. This primarily prevents connection/in-flight growth and accidental writes; an idle
unused pool has a very small RSS cost.

### Topology Recipes

Standalone is mainly for local development:

```properties
reactor.cache.redis.topology=standalone
reactor.cache.redis.host=127.0.0.1
reactor.cache.redis.port=6379
```

Sentinel is the right fit when Redis has one writable primary and replicas. The library asks Sentinel for the current master, opens native TCP pools to that master, and refreshes discovery after socket errors or `READONLY` responses:

```properties
reactor.cache.redis.topology=sentinel
reactor.cache.redis.nodes=redis-sentinel-0:26379,redis-sentinel-1:26379,redis-sentinel-2:26379
reactor.cache.redis.sentinel.master-name=mymaster
reactor.cache.redis.sentinel.master-check-ms=1000
reactor.cache.redis.username=app-cache-user
reactor.cache.redis.password=${REDIS_PASSWORD}
```

`reactor.cache.redis.sentinel.master-check-ms` is intentionally separate from `reactor.cache.redis.topology-refresh-ms`. Sentinel failover needs a cheap, frequent check of the current master, while Cluster slot topology refresh can stay slower. Keep `1000` as a safe starting point; lower it only if failover recovery time is more important than a small increase in Sentinel polling.

If Sentinel itself has different ACL credentials, set them separately:

```properties
reactor.cache.redis.sentinel.username=sentinel-user
reactor.cache.redis.sentinel.password=${REDIS_SENTINEL_PASSWORD}
```

Cluster is the right fit when Redis is sharded. The library loads `CLUSTER SLOTS`, routes each key to the owning node, handles `MOVED`/`ASK`, and groups cross-slot `MGET`/`setMany` work safely:

```properties
reactor.cache.redis.topology=cluster
reactor.cache.redis.nodes=redis-cluster-0:6379,redis-cluster-1:6379,redis-cluster-2:6379
reactor.cache.redis.cluster.max-redirects=5
reactor.cache.redis.topology-refresh-ms=30000
reactor.cache.redis.database=0
```

Redis Cluster does not support database selection; `reactor.cache.redis.database` must stay `0`. If you need multi-key locality, use Redis hash tags in your own key design, for example `customer:{1001}:profile` and `customer:{1001}:orders`. Keys with the same tag route to the same slot.

Kubernetes note: Cluster nodes must announce addresses reachable from the application pod. If Redis returns pod-local or container-local addresses in `CLUSTER SLOTS`/`MOVED`, routing will fail regardless of the client.

## Production Checklist

- Use `read-only` and `write-only` for separate CQRS processes; do not open both planes by habit.
- Use bounded connection counts, max-in-flight limits, response bytes, and operation timeouts.
- Keep TTL longer than the matching projection refresh interval.
- Give every independently scheduled projection its own lock name.
- Use Sentinel or Cluster when cache availability is a production requirement.
- Run restart/failover, c64/c256 load, p99, rejection, RSS, and post-idle checks with pod limits.
- Treat a cache miss as a normal business condition. Do not retry it as a transport failure.
- Never put credentials in a tracked properties file or release artifact.

## Keep Frequent Refreshes Apart

By default, the next refresh starts one interval after the previous job finishes.
Different job durations can gradually move initially staggered projections together.
For frequent, independent refreshes, opt into a phase-anchored schedule:

```properties
sample.writer.phase-anchored=true
sample.writer.interval-ms=500
sample.writer.detail.initial-delay-ms=2000
sample.writer.segment.initial-delay-ms=2100
sample.writer.status.initial-delay-ms=2200
sample.writer.campaign.initial-delay-ms=2300
sample.writer.meta.initial-delay-ms=2400
```

Each projection keeps its startup phase on a monotonic clock. A late job skips
missed time slots instead of creating a catch-up burst. The same projection never
runs concurrently with itself. The existing scheduler thread limit, Redis lease,
fence, TTL and shutdown rules still apply. No additional worker or queue is added.
The default is `false`; keep it when an interval of rest **after completion** is
part of your workload contract. Run-once mode is unaffected. TTL must still exceed
the interval plus the longest expected job/outage and your safety margin.

This option controls start times, not execution latency. It does not
guarantee a lower job p99 and is not a new production default.

## Glossary

| Term | Meaning |
| --- | --- |
| Projection | A read model prepared for one endpoint or query shape |
| Snapshot | One versioned, consistently published projection data set |
| Fenced lock | A distributed lock whose ownership token prevents a stale writer from publishing |
| Access mode | Which native transport plane is created: read, write, or both |
| Sentinel | Redis primary discovery and failover using Sentinel nodes |
| Cluster | Redis slot distribution across multiple primary nodes |
| In-flight | Operations started but not yet completed |
| Native handle | A small Java-visible id for a response body that remains in Rust memory |

Release details: [java-rust-cache 0.9.3](docs/RELEASE_NOTES_v0.9.3.md).
