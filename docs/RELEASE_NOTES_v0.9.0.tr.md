# java-rust-cache 0.9.0

`java-rust-cache` 0.9.0, Redis okumalarını ve heap kopyalarını azaltmak için isteğe bağlı L1 okuma ve sahipli JSON ekler.

- **İsteğe Bağlı L1:** Snapshot fencing, kilitler ve rol ayrımını koruyarak isteğe bağlı L1 cache ve sahipli JSON eklendi.
- **Ekosistem Uyumu:** REST 4.8.0, Dubbo 0.9.0, Spring Dubbo 0.8.0, agent 0.7.1 ve model/interfaces 0.5.0 uyumludur.
- **ABI Uyumu:** JAR içindeki native runtime ile derleyin; REST 29, Dubbo 7, Spring Dubbo 3, Redis 6, Glowroot 6 korundu.
