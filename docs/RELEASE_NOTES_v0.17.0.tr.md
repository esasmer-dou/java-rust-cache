# java-rust-cache 0.17.0

Redis ABI 6 uyumluluğunu koruyarak native Redis FFI güvenliğini, OpenMetrics havuz metriklerini ve allocation bütçelerini sertleştirir.

- **Native FFI ve Fuzzing:** JNI guard, sıfır unwrap/expect lint'leri ve RESP fuzzing içeren `rust-spring v4.17.0` paketlendi.
- **Havuz Telemetrisi:** Native Redis havuz ve snapshot metrikleri standart Prometheus `# TYPE` başlıklarıyla sunuldu.
- **Allocation Kapısı:** Hot-path `bytes/req` bütçe testleri eklendi; `rust-java-rest` 4.17.0 ve Dubbo 0.17.0 ile uyumludur.
