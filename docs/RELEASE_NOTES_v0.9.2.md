# java-rust-cache 0.9.2

## English

`java-rust-cache` 0.9.2 aligns with REST 4.8.2 and trims JNI buffer reallocations and Java header map allocations.

- **Response Lifecycle:** Bounded size hints curb JNI buffer growth; untouched JSON headers skip Java map allocations.
- **Benchmark Validation:** 16- and 64-connection detail/segment runs passed RPS, p99, and RSS gates with zero errors.
- **Release Compatibility:** Pair `java-rust-cache:0.9.2` with REST 4.8.2; Redis ABI 6, TTL, and topology unchanged.

---

## Türkçe

`java-rust-cache` 0.9.2, REST 4.8.2 ile hizalanır; HTTP yanıtlarında JNI tampon ve Java başlık tahsislerini azaltır.

- **Yanıt Yaşam Döngüsü:** Sınırlı boyut ipuçları JNI tampon büyümesini azaltır; değişmeyen JSON yanıtlarında map açılmaz.
- **Ölçüm Doğrulaması:** 16 ve 64 bağlantılı detay/segment testleri sıfır hatayla RPS, p99 ve RSS bellek eşiklerini geçti.
- **Sürüm Uyumu:** `java-rust-cache:0.9.2` sürümünü REST 4.8.2 ile kullanın; Redis ABI 6, TTL ve topoloji değişmedi.
