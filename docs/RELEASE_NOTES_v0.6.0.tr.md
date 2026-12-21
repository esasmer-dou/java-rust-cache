# java-rust-cache 0.6.0

`java-rust-cache` 0.6.0, Redis G/Ç'yi Rust'ta tutarak declarative annotation ve başlatıcılarla kurulumu sadeleştirir.

- **Declarative Reader:** `@EnableRustCache` ve `@GenerateProjectionReader` (`@ProjectionIdRead`, `@ProjectionIndexRead`) eklendi.
- **Derleme Doğrulaması:** Generic sözleşmeler, boş ön ekler ve geçersiz imzalar `codegen` JAR içinde derlemede doğrulanır.
- **Writer Yaşam Döngüsü:** `ProjectionWriterApplication.runCache` eklendi; `rust-java-rest:4.1.0` ve Redis ABI 6 ile uyumlu.
