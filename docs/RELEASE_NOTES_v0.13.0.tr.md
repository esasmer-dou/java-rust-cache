# 0.13.0: Beklemesiz L1 Pinleri, Hizalanmış Şeritler, Kilitsiz Redis Hızlı Yolları ve REST 4.13.0 Uyumu

[English](RELEASE_NOTES_v0.13.0.md) | [Turkish](RELEASE_NOTES_v0.13.0.tr.md)

## Yükseltme

Maven bağımlılığını `com.reactor:java-rust-cache:0.13.0` sürümüne güncelleyin ve REST/platform
`4.13.0` ile hizalayın. Cache kod üretecini kullanıyorsanız onun classifier bağımlılığını da
`0.13.0` yapın. Paketli native ikililer `rust-spring` `d72c2ae` (`Native Build #49013996494`)
kaynağından senkronize edildi; Redis JNI ABI `6` değişmedi (`K-001`).

## Neler Değişti

- **Beklemesiz `VersionedL1Cache` pinleri ve önbellek-satırı hizalı şeritler (`M-05`):**
  L1 snapshot sabitleme yolundaki kilit çekişmesi kaldırıldı, false sharing'i önlemek için
  sıcak sayaçlar/şeritler hizalandı, native ABI kontrolü önbelleklendi ve bekleyen async
  tamamlamalar kilitsiz slotlara taşındı.
- **Kilitsiz Rust Redis ve `edge_cache` hızlı yolları (`M-05`, `rust-spring` `d72c2ae`):**
  Beklemesiz `fast_clients()` slotları, toplu async `GET` ve sadeleştirilmiş `edge_cache` /
  `outbound_http` JNI geçişleri eklendi (`M-01` ve `M-03` ile birlikte).
- **Ölçülen eşli A/B (`m05-cache-http-c8`, c=8, OpenJ9 21 `-XX:-UseJITServer`, 6 çift, 0 hata):**
  **RPS +%20,61** PASS (`3.058 -> 3.694`, %95 GA `[+13,57%, +28,09%]`), **p90 -%18,32**,
  p99 **-%0,63** PASS, CPU/istek **-%16,89** (`331,8 -> 276,1 us`), ölçüm tepesi **-13,14 MiB**,
  post-idle anon `+0,50 MiB` PASS, OpenJ9 JIT **-157,6 KB (-%12,3)**.
- **Paketli 4-platform native ikilileri:** `linux-x64`, `linux-arm64`, `macos-arm64` ve
  `windows-x64` ikilileri GLIBC `2.17` alt sınırı ve SHA-256 provenance doğrulamasıyla güncellendi.
