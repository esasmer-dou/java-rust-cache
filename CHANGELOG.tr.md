# Değişiklikler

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
