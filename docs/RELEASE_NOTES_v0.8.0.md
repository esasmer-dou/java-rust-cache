# java-rust-cache 0.8.0

## English

`java-rust-cache` 0.8.0 adds snapshot freshness controls, `Utf8JsonWriter`, and lower RESP fragmentation with REST 4.7.0.

- **Freshness & Errors:** `CacheFreshness` checks age with zero extra Redis cmds; problem adapter maps 404 vs 503.
- **Lean I/O Paths:** `Utf8JsonWriter` and RESP buffering boosted Linux RPS/p99 and cut writer RSS to 91.38 MiB.
- **Release Compatibility:** Pair with REST 4.7.0 (`rust-java-jdbc:4.7.0` for writers); Redis ABI 6 unchanged.

---

## Türkçe

`java-rust-cache` 0.8.0, REST 4.7.0 ile snapshot güncellik denetimi, `Utf8JsonWriter` ve yalın RESP yazımı sunar.

- **Güncellik ve Hatalar:** `CacheFreshness` ek Redis komutu olmadan yaşı denetler; problem adapter 404 ve 503 ayırır.
- **Yalın G/Ç Yolları:** `Utf8JsonWriter` ve RESP tamponlama Linux RPS/p99'u artırdı; writer RSS 91,38 MiB'ye düştü.
- **Sürüm Uyumu:** REST 4.7.0 ile eşleştirin (writer için `rust-java-jdbc:4.7.0`); 4 platformda ABI 6 değişmedi.
