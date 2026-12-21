# java-rust-cache 0.7.0

## English

`java-rust-cache` 0.7.0 aligns with `rust-java-rest:4.2.0` (REST ABI 26) and isolates build-time codegen from runtime JARs.

- **Runtime Isolation:** Keeps `codegen` out of runtime JARs; single-role starters omit disabled transport planes.
- **Native Provenance:** Rebuilt binaries record REST 26, Dubbo 7, Redis 6 ABIs; do not reuse REST ABI 24 binaries.

---

## Türkçe

`java-rust-cache` 0.7.0, `rust-java-rest:4.2.0` (REST ABI 26) ile hizalanır ve derleme kod üretimini runtime JAR'dan ayırır.

- **Runtime Yalıtımı:** `codegen` ayrı tutulur; salt okunur/yazılır starter paketleri kapalı aktarım katmanlarını açmaz.
- **Native Doğrulama:** Windows/Linux binary'leri REST 26, Dubbo 7, Redis 6 ABI ile yenilendi; ABI 24 dosyaları kullanmayın.
