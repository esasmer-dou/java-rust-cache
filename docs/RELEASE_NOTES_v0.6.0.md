# java-rust-cache 0.6.0

## English

`java-rust-cache` 0.6.0 simplifies reader/writer setup with declarative annotations while keeping Redis I/O in Rust.

- **Declarative Readers:** Adds `@EnableRustCache`, `@GenerateProjectionReader`, and projection read bindings.
- **Build Validation:** Validates generic contracts, blank prefixes, and bad signatures in the build-only `codegen` JAR.
- **Writer Lifecycle:** Adds `ProjectionWriterApplication.runCache`; pairs with `rust-java-rest:4.1.0` on Redis ABI 6.

---

## Türkçe

`java-rust-cache` 0.6.0, Redis G/Ç'yi Rust'ta tutarak declarative annotation ve başlatıcılarla kurulumu sadeleştirir.

- **Declarative Reader:** `@EnableRustCache` ve `@GenerateProjectionReader` (`@ProjectionIdRead`, `@ProjectionIndexRead`) eklendi.
- **Derleme Doğrulaması:** Generic sözleşmeler, boş ön ekler ve geçersiz imzalar `codegen` JAR içinde derlemede doğrulanır.
- **Writer Yaşam Döngüsü:** `ProjectionWriterApplication.runCache` eklendi; `rust-java-rest:4.1.0` ve Redis ABI 6 ile uyumlu.
