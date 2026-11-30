# java-rust-cache

[English](README.md) | [Türkçe](README.tr.md)

[![Release](https://img.shields.io/badge/release-0.11.0-blue.svg)](https://github.com/esasmer-dou/java-rust-cache/releases/tag/v0.11.0)
[![REST Line](https://img.shields.io/badge/rust--java--rest-4.11.0-green.svg)](https://github.com/esasmer-dou/rust-java-rest/releases/tag/v4.11.0)
[![Java](https://img.shields.io/badge/Java-21-orange.svg)](https://adoptium.net/)

**A minimal, reflection-free Redis client for Java 21 powered by a Rust native I/O plane.**

No Jedis, Lettuce, Spring Data Redis, or Netty. Java owns cache policies, projections, and TTL rules; Rust handles RESP2 framing, connection pools, Sentinel/Cluster routing, and memory-bounded I/O over JNI.

---

## Key Features

- **Split CQRS read/write planes:** Configure `access-mode=read-only` on APIs (no write pool created) and `access-mode=write-only` on scheduled materializers (no read pool or HTTP server created).
- **Standalone, Sentinel, and Cluster:** Built-in master discovery, failover refresh, and `MOVED`/`ASK` slot routing.
- **Versioned JSON snapshots & fenced publishing:** Atomic lock + fencing token + batched snapshot writes (`snapshot-batch-enabled=true` by default in `0.10.0`).
- **Native snapshot HTTP transfer:** L1-backed replies `>= 64 KiB` write straight to the native HTTP buffer without a Java `byte[]` copy (`native-snapshot-enabled=true` by default in `0.10.0`).
- **Bundled natives:** Linux x64 (GLIBC 2.17+), Linux ARM64, Windows x64, and macOS ARM64 binaries are packaged automatically.

---

## Quick Start (5 Minutes)

### 1. Add Maven Dependency

Recommended with `rust-java-platform-parent` (`4.11.0`):

```xml
<!-- For a REST API that only reads prepared JSON -->
<dependency>
  <groupId>com.reactor</groupId>
  <artifactId>rust-java-starter-cache-reader</artifactId>
</dependency>

<!-- Or for a scheduled job that writes snapshots from DB to Redis -->
<dependency>
  <groupId>com.reactor</groupId>
  <artifactId>rust-java-starter-cache-writer</artifactId>
</dependency>
```

Or add the library directly:

```xml
<dependency>
  <groupId>com.reactor</groupId>
  <artifactId>java-rust-cache</artifactId>
  <version>0.11.0</version>
</dependency>
```

### 2. Configure Redis (`rust-spring.properties`)

```properties
reactor.cache.redis.topology=standalone
reactor.cache.redis.access-mode=read-only
reactor.cache.redis.host=127.0.0.1
reactor.cache.redis.port=6379
reactor.cache.redis.read-connections=4
reactor.cache.redis.max-read-inflight=64
```

### 3. Read or Write Snapshots

```java
RustCacheConfig config = RustCacheConfig.fromProperties();
try (RustCache cache = RustCache.open(config)) {
    byte[] payload = cache.getBytes("customers:v1:42");
    if (payload != null) {
        return RawResponse.json(payload);
    }
}
```

For declarative versioned projections and zero-copy HTTP helpers (`CacheResponses.ownedJson(...)`), see the [Cache Reader](https://github.com/esasmer-dou/rest-sample-cache-reader) and [Cache Writer](https://github.com/esasmer-dou/rest-sample-cache-writer) samples.

---

## Topology Recipes

### Standalone (Local / Dev)

```properties
reactor.cache.redis.topology=standalone
reactor.cache.redis.host=127.0.0.1
reactor.cache.redis.port=6379
```

### Redis Sentinel (HA Primary + Failover)

```properties
reactor.cache.redis.topology=sentinel
reactor.cache.redis.nodes=sentinel-1:26379,sentinel-2:26379,sentinel-3:26379
reactor.cache.redis.sentinel.master-name=mymaster
reactor.cache.redis.sentinel.master-check-ms=5000
reactor.cache.redis.password=${REDIS_PASSWORD}
```

### Redis Cluster (Sharded Slots)

```properties
reactor.cache.redis.topology=cluster
reactor.cache.redis.nodes=redis-0:6379,redis-1:6379,redis-2:6379
reactor.cache.redis.cluster.max-redirects=5
reactor.cache.redis.topology-refresh-ms=30000
```

---

## Tuning Guide

### Recipe 1: Low-Memory REST Reader (`1 CPU / 128 MiB`)

```properties
reactor.cache.redis.access-mode=read-only
reactor.cache.redis.read-connections=2
reactor.cache.redis.max-read-inflight=32
reactor.cache.redis.connect-timeout-ms=1000
reactor.cache.redis.read-timeout-ms=500
reactor.cache.redis.max-response-bytes=2097152
reactor.cache.http.native-snapshot-enabled=true
reactor.cache.http.native-snapshot-min-bytes=65536
```

### Recipe 2: Scheduled DB-to-Redis Writer

```properties
reactor.cache.redis.access-mode=write-only
reactor.cache.redis.write-connections=2
reactor.cache.redis.max-write-inflight=16
reactor.cache.redis.write-timeout-ms=2000
reactor.cache.redis.snapshot-batch-enabled=true
```

### Recipe 3: High-Throughput Read API (`2–4 CPU`)

```properties
reactor.cache.redis.access-mode=read-only
reactor.cache.redis.read-connections=8
reactor.cache.redis.max-read-inflight=128
reactor.cache.redis.read-timeout-ms=500
```

### Kubernetes Native Extraction Directory

In read-only root filesystems, point native extraction to an `emptyDir` mount:

```yaml
env:
  - name: REACTOR_CACHE_NATIVE_EXTRACT_DIR
    value: /app/.java-rust-cache/native
```

### Key Properties Reference

| Property | Default | Description |
| --- | --- | --- |
| `reactor.cache.redis.topology` | `standalone` | `standalone`, `sentinel`, or `cluster` |
| `reactor.cache.redis.access-mode` | `read-write` | `read-only`, `write-only`, or `read-write` |
| `reactor.cache.redis.read-connections` | `4` | Max pooled read connections per endpoint |
| `reactor.cache.redis.write-connections` | `2` | Max pooled write connections per endpoint |
| `reactor.cache.redis.max-read-inflight` | `64` | Bounded concurrent read operations |
| `reactor.cache.redis.max-write-inflight` | `16` | Bounded concurrent write operations |
| `reactor.cache.redis.snapshot-batch-enabled` | `true` | Batched lock/fence/data/pointer/unlock commit |
| `reactor.cache.http.native-snapshot-enabled` | `true` | Zero-copy native transfer for L1 replies `>= 64 KiB` |

---

## Documentation & Samples

- [Versioned L1 Cache Guide](docs/versioned-l1.md) · [Operations Guide](docs/functional-operations.md) · [Native Availability](docs/native-availability.md)
- [Release Notes (v0.11.0)](docs/RELEASE_NOTES_v0.11.0.md) · [Changelog](CHANGELOG.md)
- **Live Samples:** [rest-sample-cache-reader](https://github.com/esasmer-dou/rest-sample-cache-reader) · [rest-sample-cache-writer](https://github.com/esasmer-dou/rest-sample-cache-writer)
