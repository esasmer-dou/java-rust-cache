# java-rust-cache 0.11.0

## English

`java-rust-cache` 0.11.0 delivers lock-free versioned L1 hits and zero-allocation reader lookups with lower peak memory.

- **Zero-Allocation L1:** Removes `LongAdder` JIT overhead and key formatting in `VersionedJsonCacheReader` and L1.
- **OpenJ9 Benchmarks:** Delivers +14.93% mean RPS, -13.57% CPU/req, -1.01 MiB steady RSS, -58.71 MiB peak RAM.
- **Release Compatibility:** Pair `com.reactor:java-rust-cache:0.11.0` with REST 4.11.0 (4 targets); Redis ABI 6 unchanged.

---

## Türkçe

`java-rust-cache` 0.11.0, kilitsiz sürümlü L1 cache isabetleri ve sıfır tahsisli okuma yollarıyla tepe belleği düşürür.

- **Sıfır Tahsisli L1:** `VersionedJsonCacheReader` ve L1 yollarında `LongAdder` JIT yükü ile gereksiz formatlama kalktı.
- **OpenJ9 Ölçümleri:** +%14,93 ortalama RPS, -%13,57 CPU/istek, -1,01 MiB RSS ve -58,71 MiB tepe bellek sağlandı.
- **Sürüm Uyumu:** `java-rust-cache:0.11.0` sürümünü REST 4.11.0 ile kullanın; 4 platformda Redis ABI 6 korundu.
