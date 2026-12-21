# java-rust-cache 0.5.0

## English

`java-rust-cache` 0.5.0 cuts boilerplate and splits reader and writer contracts while keeping Redis I/O in Rust.

- **Role-Split APIs:** Separates `VersionedJsonCacheReader` and `VersionedJsonCacheWriter` for single-role apps.
- **Codegen & Responses:** Adds projection codegen in `codegen` JAR plus `CacheResponses` and `CacheResponsePolicy`.
- **API Cleanup:** Replaces `RustCache.versionedJson` shortcuts; aligns with `rust-java-rest:4.0.0` on Redis ABI 6.

---

## Türkçe

`java-rust-cache` 0.5.0, Redis aktarımını Rust'ta tutarak şablon kodu azaltır ve reader/writer sözleşmelerini ayırır.

- **Rol Bazlı API:** Salt okunur/yazılır süreçler için `VersionedJsonCacheReader` ve `VersionedJsonCacheWriter` ayrıldı.
- **Codegen ve Yanıtlar:** Ayrı `codegen` JAR içinde kayıt üretimi ile `CacheResponses` ve `CacheResponsePolicy` eklendi.
- **API Temizliği:** Eski `RustCache.versionedJson` kısayolları kalktı; `rust-java-rest:4.0.0` ve Redis ABI 6 ile uyumlu.
