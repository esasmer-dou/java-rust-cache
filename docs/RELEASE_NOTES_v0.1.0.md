# java-rust-cache 0.1.0

## English

`java-rust-cache` 0.1.0 is the initial stable Rust-JNI Redis cache library without Jedis, Lettuce, Netty, or reflection.

- **Core Cache APIs:** Provides `versionedJsonReader`, `versionedJsonWriter`, and a Redis lock helper via Rust JNI TCP.
- **Packaged Native Loading:** Bundles Windows/Linux x64 binaries, reusing `rust-java-rest` or extracting to native dir.
- **Scope & Validation:** Passed soak and reconnect checks; targets standalone Redis or K8s DNS (no TLS/Cluster).

---

## Türkçe

`java-rust-cache` 0.1.0, Jedis, Lettuce, Netty veya reflection gerektirmeyen minimalist Rust-JNI Redis cache kütüphanesidir.

- **Temel Cache API:** Rust JNI TCP G/Ç üzerinde `versionedJsonReader`, `versionedJsonWriter` ve Redis kilit yardımcısı sunar.
- **Paketli Native Yükleme:** Windows/Linux x64 binary içerir; `rust-java-rest` köprüsünü veya extract dizinini kullanır.
- **Kapsam ve Doğrulama:** Çok thread'li yük ve yeniden bağlanma testlerinden geçti; standalone Redis ve K8s DNS hedefler.
