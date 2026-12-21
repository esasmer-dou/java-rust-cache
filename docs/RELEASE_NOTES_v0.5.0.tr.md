# java-rust-cache 0.5.0

`java-rust-cache` 0.5.0, Redis aktarımını Rust'ta tutarak şablon kodu azaltır ve reader/writer sözleşmelerini ayırır.

- **Rol Bazlı API:** Salt okunur/yazılır süreçler için `VersionedJsonCacheReader` ve `VersionedJsonCacheWriter` ayrıldı.
- **Codegen ve Yanıtlar:** Ayrı `codegen` JAR içinde kayıt üretimi ile `CacheResponses` ve `CacheResponsePolicy` eklendi.
- **API Temizliği:** Eski `RustCache.versionedJson` kısayolları kalktı; `rust-java-rest:4.0.0` ve Redis ABI 6 ile uyumlu.
