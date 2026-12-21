# java-rust-cache 0.3.1

`java-rust-cache` 0.3.1, iş dönüşümlerini ve sınırlı zamanlamayı açık tutarak projection writer başlangıcını sadeleştirir.

- **Doğrudan Başlatıcılar:** `ProjectionWriterApplication.run` ve `start` eklendi; `CacheProperties` `ModuleContext` ile açıldı.
- **Ayarlar ve Uyum:** Zamanlayıcı, timeout, thread adı ve tipli varsayılanlar eklendi; mevcut API ve Redis ABI 5 korundu.
