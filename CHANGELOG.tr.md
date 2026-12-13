# Değişiklikler

## [0.14.0] - 2026-12-13

- İstek başı asenkron zaman aşımı sarmalayıcıları tek tahsisli `PendingFuture` ile değiştirildi ve L1 sürümlü okuyucu sıcak yolları yalınlaştırıldı; native katmandaki RESP2 ardışık düzenli asenkron Redis okuma hatları, 32 KiB kilitsiz küme yönlendirmesi ve beklemesiz sürüm okumalarıyla birleştirildi (OpenJ9 21 eşli A/B `c=16`: RPS +%49,75 PASS, p99 -%56,52 / havuzlu -%65,10 PASS, CPU/istek -%33,33, ölçüm tepesi -29,60 MiB PASS, boştaki anon -0,89 MiB PASS, OpenJ9 JIT -182,4 KB / -%21,4).
- REST/platform `4.14.0` ile hizalandı; paketli 4-platform native ikililer `rust-spring` `c2db915` (`Native Build #49112741454`; GLIBC `2.17` alt sınırı, SHA-256 provenance doğrulamalı) kaynağından senkronize edildi. Redis ABI `6` değişmedi.
- [Geçiş notları](docs/RELEASE_NOTES_v0.14.0.tr.md).

## [0.13.0] - 2026-12-12

- Beklemesiz `VersionedL1Cache` pinleri, önbellek-satırı hizalı durum/şerit sayaçları, önbellekli native ABI kontrolü ve kilitsiz bekleyen async slotları eklendi (`M-05`; `m05-cache-http-c8`: RPS +%20,61 PASS, p90 -%18,32, CPU/istek -%16,89, ölçüm tepesi -13,14 MiB, OpenJ9 JIT -157,6 KB / -%12,3).
- REST/platform `4.13.0` ile hizalandı; paketli 4-platform native ikililer `rust-spring` `d72c2ae` (`Native Build #49013996494`, `M-05`/`M-01`/`M-03`; GLIBC `2.17` alt sınırı, SHA-256 provenance doğrulamalı) kaynağından senkronize edildi. Redis ABI `6` değişmedi (`K-001`).
- [Geçiş notları](docs/RELEASE_NOTES_v0.13.0.tr.md).

## [0.12.0] - 2026-12-12

- REST/platform `4.12.0` ile hizalandı (`N-04` REST JIT/JSON iyileştirmeleri ve `N-01` binary request envelope dahil).
- Paketli 4-platform native ikililer `rust-spring` `7e37900` kaynağından senkronize edildi (`N-05`, `N-03`, `N-01`; GLIBC `2.17` alt sınırı, SHA-256 provenance doğrulamalı). Redis ABI `6` değişmedi.
- [Geçiş notları](docs/RELEASE_NOTES_v0.12.0.tr.md).

## [0.11.0] - 2026-11-29

- Kilitsiz `VersionedL1Cache` isabet yolu (`O-05`) ve sıfır-tahsis `L1VersionedJsonCacheReader` / `VersionedJsonCacheReader` okuma yolu (`O-11`) ile OpenJ9 `LongAdder` / `Striped64` JIT sıçramaları kaldırıldı (`faz3-cache-c16`: RPS +%14,93 / medyan +%12,31, CPU/istek -%13,57, steady RSS -1,01 MiB, yaşam boyu tepe -58,71 MiB).
- REST/platform `4.11.0` ile hizalandı; paketli 4 platform native ikilisi `rust-spring` `38dbc92` kaynağından senkronize edildi. Redis ABI `6` değişmedi.
- [Geçiş notları](docs/RELEASE_NOTES_v0.11.0.tr.md).

## [0.10.0] - 2026-11-29

- 64 KiB ve üzeri L1 tabanlı HTTP yanıtlarında native snapshot devri varsayılan açık
  (kapatmak için `reactor.cache.http.native-snapshot-enabled=false`).
- Snapshot birleştirme varsayılan açık (kapatmak için `reactor.cache.redis.snapshot-batch-enabled=false`).
- REST/platform 4.10.1 ile hizalandı; paketli native dosyalar rust-spring `171dce2` kaynağından. Redis ABI 6 değişmedi.
- [Geçiş notları](docs/RELEASE_NOTES_v0.10.0.tr.md).

## [0.9.3] - 2026-11-24

- Kimlikle yapılan senkron JSON okumaları, veri sürümünün anahtar önekini yeniden kullanır. Redis anahtarları ve JNI ABI değişmedi.
- [Geçiş notları](docs/RELEASE_NOTES_v0.9.3.tr.md).

## [0.9.2] - 2026-11-01

- REST/platform 4.8.2 ve sınırlı yanıt tamponları kullanan native runtime ile hizalandı.
- Redis ABI 6, ayarlar ve topoloji davranışı değişmedi.
- [Geçiş notları](docs/RELEASE_NOTES_v0.9.2.tr.md).

## [0.9.1] - 2026-10-30

- Linux ARM64 ve macOS ARM64 platform manifestleri, paketlenen dosyaların gerçek
  özetleriyle düzeltilir. ARM için yalnız derleme doğrulaması olduğu belirtilir.
- Kaynak dizini yerine üretilen JAR da kontrol edilir. Hatalı manifest reddedilir.
- REST/platform 4.8.1 ile hizalanır. Cache API'si, ABI ve native dosyalar değişmez.
- [Geçiş notları](docs/RELEASE_NOTES_v0.9.1.tr.md).

## [0.9.0] - 2026-10-29

[Yayımlanmış sürüm notlarını](docs/RELEASE_NOTES_v0.9.0.tr.md) inceleyin.
