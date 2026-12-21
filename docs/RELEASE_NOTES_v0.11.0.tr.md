# java-rust-cache 0.11.0

`java-rust-cache` 0.11.0, kilitsiz sürümlü L1 cache isabetleri ve sıfır tahsisli okuma yollarıyla tepe belleği düşürür.

- **Sıfır Tahsisli L1:** `VersionedJsonCacheReader` ve L1 yollarında `LongAdder` JIT yükü ile gereksiz formatlama kalktı.
- **OpenJ9 Ölçümleri:** +%14,93 ortalama RPS, -%13,57 CPU/istek, -1,01 MiB RSS ve -58,71 MiB tepe bellek sağlandı.
- **Sürüm Uyumu:** `java-rust-cache:0.11.0` sürümünü REST 4.11.0 ile kullanın; 4 platformda Redis ABI 6 korundu.
