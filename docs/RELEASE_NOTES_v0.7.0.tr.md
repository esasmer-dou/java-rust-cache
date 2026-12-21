# java-rust-cache 0.7.0

`java-rust-cache` 0.7.0, `rust-java-rest:4.2.0` (REST ABI 26) ile hizalanır ve derleme kod üretimini runtime JAR'dan ayırır.

- **Runtime Yalıtımı:** `codegen` ayrı tutulur; salt okunur/yazılır starter paketleri kapalı aktarım katmanlarını açmaz.
- **Native Doğrulama:** Windows/Linux binary'leri REST 26, Dubbo 7, Redis 6 ABI ile yenilendi; ABI 24 dosyaları kullanmayın.
