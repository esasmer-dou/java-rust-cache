# java-rust-cache 0.7.2

`java-rust-cache` 0.7.2, `rust-java-rest:4.4.0` ile hizalanır ve Glowroot için isteğe bağlı Redis zamanlaması ekler.

- **Mikro Telemetri:** Ana uygulama etkinleştirdiğinde native Redis zamanlama özetleri Glowroot düzlemine aktarılır.
- **ABI Uyumu:** Cache davranışı ve API değişmedi; paketli binary'ler REST 28, Dubbo 7, Redis 6 ve Glowroot 1 taşır.
