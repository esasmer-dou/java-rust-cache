# java-rust-cache 0.9.1

## English

`java-rust-cache` 0.9.1 is a packaging patch regenerating native manifests to fix Linux and macOS ARM64 hash mismatches.

- **ARM64 Packaging Fix:** Regenerates sidecar manifests from packaged binaries and adds a JAR verification gate.
- **Unchanged Binaries:** All four native runtime binaries remain byte-identical with no native rebuild required.
- **Release Compatibility:** Pair with REST 4.8.1 (samples 0.8.1, model 0.5.1, utility 0.5.1); Redis ABI 6 unchanged.

---

## Türkçe

`java-rust-cache` 0.9.1, Linux ve macOS ARM64 hash uyuşmazlıklarını gidermek için native manifest dosyalarını yeniler.

- **ARM64 Paketleme Düzeltmesi:** ARM64 loader doğrulaması için yan manifest dosyaları yenilendi ve paketli JAR kontrolü eklendi.
- **Değişmeyen Binary:** Dört platformun native runtime binary dosyaları bayt düzeyinde aynıdır; derleme gerekmez.
- **Sürüm Uyumu:** REST 4.8.1 (samples 0.8.1, model 0.5.1, utility 0.5.1) ile eşleştirin; Redis ABI 6 korundu.
