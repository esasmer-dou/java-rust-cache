# java-rust-cache 0.9.3

## English

`java-rust-cache` 0.9.3 caches the Redis key prefix per snapshot version to speed up synchronous ID lookups.

- **Key Prefix Reuse:** `VersionedJsonCacheReader.getById` builds the key prefix once per version, keeping layout.
- **Latency & Memory:** On REST 4.9.0 (16 conn), detail reads gained +3.5% RPS, p99 47.4->46.5 ms, RSS 100.15->91.60.
- **Release Compatibility:** Update `java-rust-cache:0.9.3`; REST, TTLs, native binaries, and Redis ABI 6 unchanged.

---

## Türkçe

`java-rust-cache` 0.9.3, Redis key ön ekini snapshot sürümü başına bir kez üreterek kimlik okumalarını hızlandırır.

- **Key Ön Eki:** `VersionedJsonCacheReader.getById`, key yapısını koruyarak ön eki sürüm başına bir kez üretir.
- **Gecikme ve Bellek:** REST 4.9.0 (16 conn) testinde +%3,5 RPS, p99 47,4->46,5 ms ve tepe RSS 100,15->91,60 MiB oldu.
- **Sürüm Uyumu:** `java-rust-cache:0.9.3` sürümüne güncelleyin; REST, TTL, native binary ve Redis ABI 6 değişmedi.
