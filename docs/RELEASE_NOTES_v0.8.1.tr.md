# java-rust-cache 0.8.1

`java-rust-cache` 0.8.1, hızlı açılış/kapanış döngülerinde telemetri exporter temizliğini düzelten native runtime içerir.

- **Exporter Sahipliği:** İlk çalışmadan önce iptal edilen telemetri artık exporter kilidini bırakır ve sonraki açılış geçer.
- **Korunan Cache API:** Redis komutları, erişim modları, TTL, snapshot fencing, Java API ve havuz ayarları değişmedi.
- **Sürüm Uyumu:** REST 4.7.1 ile hizalayın; 4 platform native runtime ile Redis ABI 6 ve Glowroot ABI 6 korundu.
