# 0.11.0: Kilitsiz Sürümlü L1 Önbellek ve Sıfır-Tahsis Okuyucu Hızlı Yolu

[English](RELEASE_NOTES_v0.11.0.md) | [Turkish](RELEASE_NOTES_v0.11.0.tr.md)

## Yükseltme

Maven bağımlılığını `com.reactor:java-rust-cache:0.11.0` sürümüne yükseltin ve REST/platform
`4.11.0` ile hizalayın. Kod üreticisini kullanıyorsanız classifier bağımlılığını da `0.11.0`
yapın. Paketli native ikililer `rust-spring` `38dbc92` kaynağından senkronize edildi;
Redis JNI ABI `6` değişmedi.

## Neler Değişti

- **`VersionedL1Cache` hızlı yolu (`O-05`):** Sürümlü L1 önbellek isabetlerindeki `LongAdder` /
  `Striped64` OpenJ9 JIT şişmesi ve isabet başı tahsis yükü kaldırıldı; OpenJ9 derlemeleri
  `profiled hot`/`very-hot` sıçramaları yerine kompakt `warm` katmanında kaldı.
- **Sıfır-tahsis sürümlü okuyucu yolu (`O-11`):** `L1VersionedJsonCacheReader` ve
  `VersionedJsonCacheReader` sıcak okuma yollarında gereksiz anahtar biçimlendirme ve ara
  tahsisler ortadan kaldırıldı.
- **Paketli native ikililer:** Dört platform (`linux-x64`, `linux-arm64`, `macos-arm64`,
  `windows-x64`) `rust-spring` `38dbc92` revizyonundan senkronize edildi (GLIBC `2.17` alt sınırı).

## Ölçümler

EmaTech eşzamanlı eşli A/B kapısı ile doğrulandı (`faz3-cache-c16`, OpenJ9 21 yerel JIT,
8/8 geçerli çift, 0 hata):

- **RPS:** ortalama **+%14,93** (medyan **+%12,31**, 8/8 galibiyet)
- **CPU / istek:** **-%13,57**
- **Bellek:** steady RSS **-1,01 MiB**, post-idle anon **-0,90 MiB**, yaşam boyu tepe
  **-58,71 MiB** (`128,89 -> 70,18 MiB`)

Bu ölçümler yukarıdaki doğrulama senaryosuna aittir; her rota için tek tip garanti değildir.
