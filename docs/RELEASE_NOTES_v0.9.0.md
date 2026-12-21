# java-rust-cache 0.9.0

## English

`java-rust-cache` 0.9.0 adds opt-in versioned L1 reads and owned JSON responses to cut Redis lookups and heap copies.

- **Opt-In L1 Cache:** Adds opt-in L1 caching and owned JSON paths while keeping fencing, locks, and role splits.
- **Ecosystem Alignment:** Coordinates with REST 4.8.0, Dubbo 0.9.0, Spring Dubbo 0.8.0, agent 0.7.1, model 0.5.0.
- **ABI Compatibility:** Rebuild with bundled native runtime; REST 29, Dubbo 7, Spring Dubbo 3, Redis 6, Glowroot 6 kept.

---

## Türkçe

`java-rust-cache` 0.9.0, Redis okumalarını ve heap kopyalarını azaltmak için isteğe bağlı L1 okuma ve sahipli JSON ekler.

- **İsteğe Bağlı L1:** Snapshot fencing, kilitler ve rol ayrımını koruyarak isteğe bağlı L1 cache ve sahipli JSON eklendi.
- **Ekosistem Uyumu:** REST 4.8.0, Dubbo 0.9.0, Spring Dubbo 0.8.0, agent 0.7.1 ve model/interfaces 0.5.0 uyumludur.
- **ABI Uyumu:** JAR içindeki native runtime ile derleyin; REST 29, Dubbo 7, Spring Dubbo 3, Redis 6, Glowroot 6 korundu.
