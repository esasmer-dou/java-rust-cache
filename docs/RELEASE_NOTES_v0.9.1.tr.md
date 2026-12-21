# java-rust-cache 0.9.1

`java-rust-cache` 0.9.1, Linux ve macOS ARM64 hash uyuşmazlıklarını gidermek için native manifest dosyalarını yeniler.

- **ARM64 Paketleme Düzeltmesi:** ARM64 loader doğrulaması için yan manifest dosyaları yenilendi ve paketli JAR kontrolü eklendi.
- **Değişmeyen Binary:** Dört platformun native runtime binary dosyaları bayt düzeyinde aynıdır; derleme gerekmez.
- **Sürüm Uyumu:** REST 4.8.1 (samples 0.8.1, model 0.5.1, utility 0.5.1) ile eşleştirin; Redis ABI 6 korundu.
