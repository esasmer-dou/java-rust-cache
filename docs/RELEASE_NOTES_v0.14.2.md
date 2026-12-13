## English

Patch release aligning `java-rust-cache` with `rust-java-rest` `4.14.2` and synchronized 4-platform native binaries from `rust-spring` `v4.14.2` (`ac5bf95`).

### Key Changes
- **Native Runtime Synchronization:** Bundles SHA-256 verified native binaries (`linux-x64`, `linux-arm64`, `macos-arm64`, `windows-x64`; GLIBC >= `2.17` floor) carrying startup-only Glowroot allocator trimming and hot-path scalar counter inlining.
- **Ecosystem Alignment:** Aligned Maven dependency versions with `rust-java-rest` / Platform `4.14.2`, `java-rust-dubbo` `0.14.2`, `java-rust-dubbo-spring-boot` `0.13.0`, and `java-rust-glowroot-agent` `0.8.0`.
- **ABI Compatibility:** Redis JNI ABI remains `6`.

---

## Türkçe

`java-rust-cache` kütüphanesini `rust-java-rest` `4.14.2` ve `rust-spring` `v4.14.2` (`ac5bf95`) 4-platform native ikilileriyle hizalayan yama sürümüdür.

### Öne Çıkan Değişiklikler
- **Native Çalışma Zamanı Senkronizasyonu:** Yalnızca başlangıçla sınırlı Glowroot bellek geri kazanımı ve sıcak yol sayaç iyileştirmelerini içeren SHA-256 doğrulamalı 4-platform ikilileri (`linux-x64`, `linux-arm64`, `macos-arm64`, `windows-x64`; GLIBC >= `2.17`) paketlendi.
- **Ekosistem Hizalaması:** Maven bağımlılık sürümleri `rust-java-rest` / Platform `4.14.2`, `java-rust-dubbo` `0.14.2`, `java-rust-dubbo-spring-boot` `0.13.0` ve `java-rust-glowroot-agent` `0.8.0` ile hizalandı.
- **ABI Uyumluluğu:** Redis JNI ABI sürümü `6` olarak korunmuştur.
