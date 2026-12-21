# java-rust-cache 0.1.0

`java-rust-cache` 0.1.0, Jedis, Lettuce, Netty veya reflection gerektirmeyen minimalist Rust-JNI Redis cache kütüphanesidir.

- **Temel Cache API:** Rust JNI TCP G/Ç üzerinde `versionedJsonReader`, `versionedJsonWriter` ve Redis kilit yardımcısı sunar.
- **Paketli Native Yükleme:** Windows/Linux x64 binary içerir; `rust-java-rest` köprüsünü veya extract dizinini kullanır.
- **Kapsam ve Doğrulama:** Çok thread'li yük ve yeniden bağlanma testlerinden geçti; standalone Redis ve K8s DNS hedefler.
