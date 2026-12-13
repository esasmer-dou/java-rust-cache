# Java-Rust Cache 0.14.0

[English](RELEASE_NOTES_v0.14.0.md) | [Türkçe](RELEASE_NOTES_v0.14.0.tr.md)

`java-rust-cache` 0.14.0, RESP2 ardışık düzenli (pipelined) asenkron Redis okuma hatları, tek tahsisli asenkron bekleme future'ları ve REST/platform `4.14.0` ile hizalanmış yalın L1 okuyucu iyileştirmeleri sunar.

### Öne Çıkanlar
- **Ardışık Düzenli Asenkron Okuma ve Future'lar:** İstek başı zaman aşımı sarmalayıcıları tek tahsisli `PendingFuture` ile değiştirildi; native katmandaki RESP2 pipelined asenkron okuma hatları, 32 KiB kilitsiz küme yönlendirmesi ve beklemesiz sürüm okumalarıyla birleştirildi.
- **Performans:** Eşleştirilmiş OpenJ9 21 ölçümlerinde (`c=16`, 0 hata) **+%49,75 RPS** (`5.482 -> 8.200`), **-%56,52 p99 gecikme** (`31,18 -> 13,16 ms`; havuzlu **-%65,10**), **-%33,33 CPU/istek**, **-29,60 MiB** ölçüm tepe RSS (`93,21 -> 63,60 MiB`), **-0,89 MiB** boştaki anon bellek ve **-%21,4 (-182,4 KB)** OpenJ9 JIT kod boyutu elde edildi.
- **Uyumluluk:** `com.reactor:java-rust-cache:0.14.0` (ve kod üretici sınıflandırıcı) bağımlılığını REST/platform `4.14.0` ile güncelleyin; paketli `linux-x64`, `linux-arm64`, `macos-arm64` ve `windows-x64` ikililerinde (`rust-spring` `c2db915`, GLIBC `2.17`+) Redis JNI ABI `6` korunur.
