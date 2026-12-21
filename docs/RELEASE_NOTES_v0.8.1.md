# java-rust-cache 0.8.1

## English

`java-rust-cache` 0.8.1 refreshes the native runtime to fix telemetry exporter cleanup on rapid start/close cycles.

- **Exporter Ownership Fix:** Canceling telemetry before first run now releases the exporter claim so next startups work.
- **Unchanged Cache APIs:** Redis commands, access modes, TTLs, fencing, Java APIs, and pool defaults remain unchanged.
- **Release Compatibility:** Align with REST 4.7.1 across 4-platform native runtimes; Redis 6 and Glowroot 6 unchanged.

---

## Türkçe

`java-rust-cache` 0.8.1, hızlı açılış/kapanış döngülerinde telemetri exporter temizliğini düzelten native runtime içerir.

- **Exporter Sahipliği:** İlk çalışmadan önce iptal edilen telemetri artık exporter kilidini bırakır ve sonraki açılış geçer.
- **Korunan Cache API:** Redis komutları, erişim modları, TTL, snapshot fencing, Java API ve havuz ayarları değişmedi.
- **Sürüm Uyumu:** REST 4.7.1 ile hizalayın; 4 platform native runtime ile Redis ABI 6 ve Glowroot ABI 6 korundu.
