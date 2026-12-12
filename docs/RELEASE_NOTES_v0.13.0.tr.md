# Java-Rust Cache 0.13.0

[English](RELEASE_NOTES_v0.13.0.md) | [Türkçe](RELEASE_NOTES_v0.13.0.tr.md)

`java-rust-cache` 0.13.0, beklemesiz (wait-free) L1 anlık görüntü sabitleme, kilitsiz Redis hızlı yolları ve REST/platform 4.13.0 uyumuyla daha yüksek işlem hacmi ve daha düşük bellek tüketimi sunar.

### Öne Çıkanlar
- **Eşzamanlılık ve Önbellekleme:** Beklemesiz L1 sabitleme, önbellek satırı hizalı sayaçlar, kilitsiz asenkron tamamlama yuvaları ve toplu asenkron `GET` gruplama sıcak yollardaki çekişmeyi ortadan kaldırır.
- **Performans:** Eşleştirilmiş OpenJ9 21 ölçümlerinde +%20,61 RPS (3.058'den 3.694'e), -%18,32 p90 gecikme, istek başına -%16,89 CPU, -13,14 MiB tepe bellek ve -%12,3 (-157,6 KB) JIT bellek izi elde edilmiştir.
- **Uyumluluk:** `com.reactor:java-rust-cache:0.13.0` (ve kod üretici sınıflandırıcı) bağımlılığını REST/platform `4.13.0` ile güncelleyin; paketlenmiş `linux-x64`, `linux-arm64`, `macos-arm64` ve `windows-x64` ikililerinde (GLIBC 2.17+) Redis JNI ABI `6` korunur.
