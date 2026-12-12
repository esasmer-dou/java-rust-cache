# 0.12.0: REST 4.12.0 Hizalaması ve Güncel 4-Platform Native Çalışma Zamanı

[English](RELEASE_NOTES_v0.12.0.md) | [Turkish](RELEASE_NOTES_v0.12.0.tr.md)

## Yükseltme

Maven bağımlılığını `com.reactor:java-rust-cache:0.12.0` sürümüne güncelleyin ve REST/platform
`4.12.0` ile hizalayın. Kod üretici classifier bağımlılığını kullanıyorsanız onu da `0.12.0`
yapın. Paketli native ikililer `rust-spring` `7e37900` kaynağından senkronize edildi; Redis
JNI ABI `6` değişmedi.

## Neler Değişti

- **REST/platform hizalaması:** `java-rust-cache`, `rust-java-rest` `4.12.0` ile hizalandı
  (`N-04` REST JIT/JSON iyileştirmeleri ve `N-01` binary request envelope dahil).
- **Paketli 4-platform native ikililer (`rust-spring` `7e37900`):** `linux-x64`, `linux-arm64`,
  `macos-arm64` ve `windows-x64` ikilileri (GLIBC `2.17` alt sınırı, SHA-256 provenance doğrulamalı)
  `N-05` (kompakt HTTP sıcak yolu ve boşta `malloc_trim`), `N-03` (sıfır-kopya async `Bytes` ve
  nesilsel `PendingAsyncTable`) ile `N-01` (8 KiB sabit worker giriş tamponu) kazanımlarını içerir.
  Redis JNI ABI `6`, ayarlar ve önbellek topoloji davranışı değişmedi.
