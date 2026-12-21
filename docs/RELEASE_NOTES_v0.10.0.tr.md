# java-rust-cache 0.10.0

`java-rust-cache` 0.10.0, native L1 snapshot aktarımını ve toplu Redis snapshot yazımını varsayılan olarak açar.

- **Native Snapshot Açık:** `native-snapshot-enabled` (>=64 KiB) varsayılan `true` oldu; 64 bağlantıda 0,967x p99 geçti.
- **Toplu Snapshot Yazımı:** `snapshot-batch-enabled` standalone ve Sentinel Redis üzerinde kira kontrolüyle varsayılan oldu.
- **Platform Uyumu:** `java-rust-cache:0.10.0` sürümünü REST 4.10.1 ile hizalayın; Redis JNI ABI 6 değişmemiştir.
