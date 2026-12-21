# java-rust-cache 0.14.0

## English

`java-rust-cache` 0.14.0 adds pipelined async Redis read lanes and single-allocation futures aligned with REST 4.14.0.

- **Pipelined Async Reads:** Uses single-allocation futures, lock-free routing, and wait-free version lookups.
- **Throughput & Memory:** Boosts async RPS +49.8%, cuts p99 -56.5%, CPU/req -33.3%, peak RAM -29.6 MiB, JIT -21.4%.
- **Release Compatibility:** Pair with `rust-java-rest` 4.14.0 across Linux/macOS/Windows; Redis JNI ABI 6 unchanged.

---

## Türkçe

`java-rust-cache` 0.14.0, REST 4.14.0 ile uyumlu pipelined asenkron Redis okuma hatları ve tek tahsisli future sunar.

- **Pipelined Asenkron Okuma:** Zaman aşımı sarmalayıcıları yerine tek tahsisli future, kilitsiz routing ve wait-free sürüm geldi.
- **Ölçüm Kazanımları:** Asenkron RPS +%49,8 arttı; p99 -%56,5, CPU -%33,3, tepe bellek -29,6 MiB ve JIT -%21,4 düştü.
- **Sürüm Uyumu:** `rust-java-rest` 4.14.0 ile kullanın; Linux/macOS/Windows binary paketlerinde ABI 6 korundu.
