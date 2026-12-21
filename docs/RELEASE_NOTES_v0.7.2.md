# java-rust-cache 0.7.2

## English

`java-rust-cache` 0.7.2 aligns with `rust-java-rest:4.4.0` and adds optional native Redis timing for Glowroot micro telemetry.

- **Micro Telemetry:** Feeds native Redis timing aggregates into the bounded Glowroot plane when enabled by host.
- **ABI Compatibility:** Cache behavior unchanged; ships binaries for REST 28, Dubbo 7, Redis 6, and Glowroot 1.

---

## Türkçe

`java-rust-cache` 0.7.2, `rust-java-rest:4.4.0` ile hizalanır ve Glowroot için isteğe bağlı Redis zamanlaması ekler.

- **Mikro Telemetri:** Ana uygulama etkinleştirdiğinde native Redis zamanlama özetleri Glowroot düzlemine aktarılır.
- **ABI Uyumu:** Cache davranışı ve API değişmedi; paketli binary'ler REST 28, Dubbo 7, Redis 6 ve Glowroot 1 taşır.
