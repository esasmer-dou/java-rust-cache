# java-rust-cache 0.8.0

`java-rust-cache` 0.8.0, REST 4.7.0 ile snapshot güncellik denetimi, `Utf8JsonWriter` ve yalın RESP yazımı sunar.

- **Güncellik ve Hatalar:** `CacheFreshness` ek Redis komutu olmadan yaşı denetler; problem adapter 404 ve 503 ayırır.
- **Yalın G/Ç Yolları:** `Utf8JsonWriter` ve RESP tamponlama Linux RPS/p99'u artırdı; writer RSS 91,38 MiB'ye düştü.
- **Sürüm Uyumu:** REST 4.7.0 ile eşleştirin (writer için `rust-java-jdbc:4.7.0`); 4 platformda ABI 6 değişmedi.
