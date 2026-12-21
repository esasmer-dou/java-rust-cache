# java-rust-cache 0.16.0

Redis ABI 6 uyumluluğunu koruyarak sürümlü L1 key yapısını, senkron Redis havuzunu ve snapshot yazımını optimize eder.

- **Sıkıştırılmış L1 Key:** Off-heap ASCII key belleği yarıya indi; 8 bayt karşılaştırma ile L1 p90 gecikmesi -%21 düştü.
- **Havuzlu Sync Arenalar:** `rust-spring` v4.16.0 ile snapshot RPS +%5,04, RSS -4,57 MiB, senkron p99 -%21 iyileşti.
- **Bellek ve Uyum:** Deferred-read tablosu 345 KiB küçüldü; `rust-java-rest` 4.16.0 ve Dubbo 0.16.0 ile uyumlu.
