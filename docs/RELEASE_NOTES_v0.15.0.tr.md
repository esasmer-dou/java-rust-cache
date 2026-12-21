# java-rust-cache 0.15.0

`java-rust-cache` 0.15.0, Redis ABI 6 üzerinde asenkron Redis HTTP hızını ve büyük L1 snapshot verimini artırır.

- **Kilitsiz Tamamlama:** Asenkron Redis HTTP yanıtlarında kilit çekişmesi kalktı (+%11,8 RPS, -%7,4 CPU, -%8,3 medyan).
- **Hızlı Büyük Snapshot:** Büyük L1 yanıtlarında çift heap kopyası kalktı (+%7,3 RPS, -%11,7 medyan, -0,56 MiB RSS).
- **Runtime ve Uyum:** `rust-spring` 4.15.0 (4 platform) içerir; REST 4.15.0 ve `java-rust-dubbo` 0.15.0 uyumludur.
