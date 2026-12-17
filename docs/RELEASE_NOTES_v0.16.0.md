## English

Performance and memory efficiency release for **java-rust-cache**, optimizing versioned L1 cache keys, synchronous Redis connection pooling, and direct snapshot commits while preserving all public APIs and Redis ABI `6`.

### Highlights
- **Compact ASCII L1 Cache Keys:** Halved off-heap key storage for ASCII cache keys and added word-wide comparisons with reduced epoch lookup overhead, improving versioned L1 snapshot p90 latency by -21%.
- **Pooled Redis Sync & Snapshot Arenas:** Bundled `rust-spring v4.16.0` native runtime with persistent pooled sync read buffers and flat reusable snapshot arenas, improving direct snapshot throughput by +5.04% while cutting steady resident memory by -4.57 MiB and p99 sync read/write latency by -21%.
- **Reduced Native Footprint:** Reduced static deferred-read table footprint by 345 KiB with fast idle sweep short-circuiting and direct-indexed one-shot tracking.
- **Ecosystem Alignment:** Aligned with `rust-java-rest` / platform `4.16.0`, `java-rust-dubbo` `0.16.0`, `java-rust-dubbo-spring-boot` `0.15.0`, and `java-rust-glowroot-agent` `0.10.0`. Native ABI contracts remain unchanged.

---

## Türkçe

Tüm açık API sözleşmelerini ve Redis ABI `6` uyumluluğunu koruyarak sürümlü L1 önbellek anahtarlarını, senkron Redis bağlantı havuzunu ve doğrudan anlık görüntü yazımını optimize eden **java-rust-cache** performans sürümüdür.

### Öne Çıkanlar
- **Sıkıştırılmış ASCII L1 Önbellek Anahtarları:** ASCII önbellek anahtarları için heap dışı depolama yarıya indirildi ve 8 baytlık hızlı karşılaştırma eklendi; sürümlü L1 anlık görüntü p90 gecikmesi -%21 azaldı.
- **Havuzlu Redis Senkron ve Anlık Görüntü Arenaları:** Kalıcı havuzlu okuma tamponları ve düz yeniden kullanılabilir anlık görüntü arenaları içeren `rust-spring v4.16.0` native motoru paketlendi; doğrudan anlık görüntü işlem hacmi +%5,04 artarken kararlı yerleşik bellek -4,57 MiB ve p99 senkron gecikme -%21 düştü.
- **Daha Düşük Native Bellek Ayak İzi:** Sabit ertelenmiş okuma tablosu belleği 345 KiB küçültüldü, boşta hızlı kısa devre taraması ve doğrudan indeksli tek seferlik izleme eklendi.
- **Ekosistem Hizalaması:** `rust-java-rest` / platform `4.16.0`, `java-rust-dubbo` `0.16.0`, `java-rust-dubbo-spring-boot` `0.15.0` ve `java-rust-glowroot-agent` `0.10.0` ile uyumludur. Native ABI sözleşmeleri değişmemiştir.
