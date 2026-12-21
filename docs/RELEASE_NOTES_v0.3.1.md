# java-rust-cache 0.3.1

## English

`java-rust-cache` 0.3.1 simplifies projection-writer startup while keeping business logic and bounded scheduling explicit.

- **Terminal Launchers:** Adds `ProjectionWriterApplication.run` and `start`, exposing `CacheProperties` via `ModuleContext`.
- **Config & Compatibility:** Adds scheduler/timeout/thread properties and typed defaults; keeps Redis ABI 5 unchanged.

---

## Türkçe

`java-rust-cache` 0.3.1, iş dönüşümlerini ve sınırlı zamanlamayı açık tutarak projection writer başlangıcını sadeleştirir.

- **Doğrudan Başlatıcılar:** `ProjectionWriterApplication.run` ve `start` eklendi; `CacheProperties` `ModuleContext` ile açıldı.
- **Ayarlar ve Uyum:** Zamanlayıcı, timeout, thread adı ve tipli varsayılanlar eklendi; mevcut API ve Redis ABI 5 korundu.
