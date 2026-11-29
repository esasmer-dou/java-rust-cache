# 0.10.0: Native Snapshot Transfer And Snapshot Batch On By Default

[English](RELEASE_NOTES_v0.10.0.md) | [Turkish](RELEASE_NOTES_v0.10.0.tr.md)

Update the Maven dependency to `com.reactor:java-rust-cache:0.10.0` and use
REST/platform `4.10.1`. If you use the cache code generator, align its classifier
dependency to the same version. The packaged natives come from rust-spring `171dce2`;
Redis JNI ABI 6 is unchanged.

## Defaults That Changed

| Setting | Before | Now | Turn off with |
| --- | --- | --- | --- |
| `reactor.cache.http.native-snapshot-enabled` | `false` | `true` | `false` |
| `reactor.cache.redis.snapshot-batch-enabled` | `false` | `true` | `false` |

Native snapshot transfer applies to L1-backed HTTP replies of at least
`reactor.cache.http.native-snapshot-min-bytes` (64 KiB by default). Smaller replies
keep the managed direct-buffer copy path.

Snapshot batch combines lock, fence, data, pointer and unlock work on standalone
and Sentinel Redis. Final commit still checks remote lease ownership and the
fencing token; partial batches never move the current pointer.

## Measurements

Both defaults passed a concurrent paired A/B gate on EmaTech (acceptance: RPS at
least 0.98x, p99 at most 1.10x, memory at most +3 MiB, no FAIL):

- Native snapshot transfer, 82 KB segment replies at 64 connections: RPS 0.996,
  p99 0.967, memory unchanged.
- Snapshot batch, reader HTTP under live writers: segment at 64 connections passed
  RPS, p99 and memory; writer CPU was equal in both arms.

These are measured workloads, not a guarantee for every route.

GitHub Packages access still requires Maven `settings.xml` with a token that
has `read:packages`. See [setup](../README.md#github-packages-access).
