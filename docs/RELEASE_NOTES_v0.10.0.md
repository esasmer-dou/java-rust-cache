# java-rust-cache 0.10.0

## English

`java-rust-cache` 0.10.0 enables native L1 snapshot transfers and batched Redis snapshot commits by default.

- **Native Snapshot Default:** Enables `native-snapshot-enabled` by default (>=64 KiB replies), passing 64-conn 0.967x p99.
- **Batched Commits:** Enables `snapshot-batch-enabled` by default on standalone and Sentinel Redis with lease checks.
- **Platform Alignment:** Align `com.reactor:java-rust-cache:0.10.0` with REST 4.10.1; Redis JNI ABI 6 unchanged.

---

## Türkçe

`java-rust-cache` 0.10.0, native L1 snapshot aktarımını ve toplu Redis snapshot yazımını varsayılan olarak açar.

- **Native Snapshot Açık:** `native-snapshot-enabled` (>=64 KiB) varsayılan `true` oldu; 64 bağlantıda 0,967x p99 geçti.
- **Toplu Snapshot Yazımı:** `snapshot-batch-enabled` standalone ve Sentinel Redis üzerinde kira kontrolüyle varsayılan oldu.
- **Platform Uyumu:** `java-rust-cache:0.10.0` sürümünü REST 4.10.1 ile hizalayın; Redis JNI ABI 6 değişmemiştir.
