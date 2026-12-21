# java-rust-cache 0.3.0

`java-rust-cache` 0.3.0, Redis protokolünü Rust'ta tutarak declarative projection runtime ve düşük kopyalı okuma sunar.

- **Projection Runtime:** `CacheProperties`, `ProjectionWriterApplication` ve `VersionedJsonProjectionMaterializer` eklendi.
- **Topoloji ve Okuma:** Native yanıt handle'ları, asenkron GET ve güçlendirilmiş Sentinel/Cluster fencing eklendi.
- **ABI Güncellemesi:** Redis native ABI 5 sürümüne geçti (paketli DLL/SO kullanın); mevcut `RustCache` ve kilitler korundu.
