# java-rust-cache 0.9.2

`java-rust-cache` 0.9.2, REST 4.8.2 ile hizalanır; HTTP yanıtlarında JNI tampon ve Java başlık tahsislerini azaltır.

- **Yanıt Yaşam Döngüsü:** Sınırlı boyut ipuçları JNI tampon büyümesini azaltır; değişmeyen JSON yanıtlarında map açılmaz.
- **Ölçüm Doğrulaması:** 16 ve 64 bağlantılı detay/segment testleri sıfır hatayla RPS, p99 ve RSS bellek eşiklerini geçti.
- **Sürüm Uyumu:** `java-rust-cache:0.9.2` sürümünü REST 4.8.2 ile kullanın; Redis ABI 6, TTL ve topoloji değişmedi.
