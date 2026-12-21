# java-rust-cache 0.13.0

## English

`java-rust-cache` 0.13.0 introduces wait-free L1 snapshot pinning and lock-free Redis fast paths aligned with REST 4.13.0.

- **Wait-Free Caching:** Adds wait-free L1 pinning, padded stripe counters, lock-free slots, and async `GET` batching.
- **Benchmark Gains:** OpenJ9 21: +20.61% RPS (3,058->3,694), -18.32% p90, -16.89% CPU/req, -13.14 MiB peak RAM.
- **Platform Compatibility:** Pair `com.reactor:java-rust-cache:0.13.0` with REST 4.13.0 (4 targets); Redis ABI 6 unchanged.

---

## Türkçe

`java-rust-cache` 0.13.0, wait-free L1 snapshot sabitleme ve kilitsiz Redis hızlı yollarıyla REST 4.13.0 uyumu sunar.

- **Wait-Free Cache:** Wait-free L1 sabitleme, hizalı sayaçlar, kilitsiz tamamlama ve toplu asenkron `GET` eklendi.
- **Ölçüm Kazanımları:** OpenJ9 21: +%20,61 RPS (3.058->3.694), -%18,32 p90, -%16,89 CPU, -13,14 MiB tepe, -%12,3 JIT.
- **Platform Uyumu:** `java-rust-cache:0.13.0` sürümünü REST 4.13.0 ile kullanın; 4 platformda Redis ABI 6 değişmedi.
