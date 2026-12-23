# java-rust-cache 0.17.0

## English

Hardens native Redis FFI safety, OpenMetrics pool telemetry, and L1/snapshot allocation budgets while keeping Redis ABI 6.

- **Native FFI & Fuzzing:** Bundles `rust-spring v4.17.0` with JNI guards, zero-panic lints, and RESP snapshot fuzzing.
- **Pool Telemetry:** Exposes native Redis pool and snapshot metrics with strict Prometheus `# TYPE` headers.
- **Allocation Gate:** Enforces hot-path `bytes/req` budget tests; aligns with `rust-java-rest` 4.17.0 and Dubbo 0.17.0.

---

## Türkçe

Redis ABI 6 uyumluluğunu koruyarak native Redis FFI güvenliğini, OpenMetrics havuz metriklerini ve allocation bütçelerini sertleştirir.

- **Native FFI ve Fuzzing:** JNI guard, sıfır unwrap/expect lint'leri ve RESP fuzzing içeren `rust-spring v4.17.0` paketlendi.
- **Havuz Telemetrisi:** Native Redis havuz ve snapshot metrikleri standart Prometheus `# TYPE` başlıklarıyla sunuldu.
- **Allocation Kapısı:** Hot-path `bytes/req` bütçe testleri eklendi; `rust-java-rest` 4.17.0 ve Dubbo 0.17.0 ile uyumludur.
