# 0.10.0: Native Snapshot Devri Ve Snapshot Birleştirme Varsayılan Açık

[English](RELEASE_NOTES_v0.10.0.md) | [Turkish](RELEASE_NOTES_v0.10.0.tr.md)

Maven bağımlılığını `com.reactor:java-rust-cache:0.10.0` yapın ve REST/platform
`4.10.1` kullanın. Cache kod üreticisini kullanıyorsanız classifier bağımlılığını da
aynı sürüme getirin. Paketli native dosyalar rust-spring `171dce2` kaynağındandır;
Redis JNI ABI 6 değişmedi.

## Değişen Varsayılanlar

| Ayar | Önce | Şimdi | Kapatmak için |
| --- | --- | --- | --- |
| `reactor.cache.http.native-snapshot-enabled` | `false` | `true` | `false` |
| `reactor.cache.redis.snapshot-batch-enabled` | `false` | `true` | `false` |

Native snapshot devri, en az `reactor.cache.http.native-snapshot-min-bytes`
(varsayılan 64 KiB) büyüklüğündeki L1 tabanlı HTTP yanıtlarına uygulanır. Daha küçük
yanıtlar sahipliği izlenen doğrudan tampon kopyasında kalır.

Snapshot birleştirme, standalone ve Sentinel Redis'te kilit, token, veri, sürüm ve
kilit bırakma işlerini birleştirir. Son yayın yine Redis'teki kilit sahibini ve
fencing token'ı kontrol eder; yarım kalan parti mevcut sürümü değiştirmez.

## Ölçümler

İki varsayılan da EmaTech'te eşzamanlı eşli A/B kapısından geçti (kabul: RPS en az
0,98x, p99 en fazla 1,10x, bellek en fazla +3 MiB, FAIL yok):

- Native snapshot devri, 64 bağlantıda 82 KB segment yanıtı: RPS 0,996, p99 0,967,
  bellek değişmedi.
- Snapshot birleştirme, canlı yazıcılar altında okuyucu HTTP: 64 bağlantıda segment
  RPS, p99 ve bellekte geçti; yazıcı CPU'su iki kolda eşitti.

Bunlar ölçülen iş yükleridir, her route için garanti değildir.

GitHub Packages erişimi için hâlâ `read:packages` yetkili token içeren Maven
`settings.xml` gerekir. Bkz. [kurulum](../README.tr.md#github-packages-access).
