# java-rust-cache 0.3.0

## English

`java-rust-cache` 0.3.0 adds a declarative projection runtime and lower-copy async reads with Redis I/O in Rust.

- **Projection Runtime:** Adds `CacheProperties`, `ProjectionWriterApplication`, `VersionedJsonProjectionMaterializer`.
- **Zero-Copy & Topology:** Adds native response handles, async GET, and hardened Sentinel/Cluster redirect and fencing.
- **ABI Update:** Advances Redis native ABI to 5 (use packaged DLL/SO); existing `RustCache` and locks stay valid.

---

## Türkçe

`java-rust-cache` 0.3.0, Redis protokolünü Rust'ta tutarak declarative projection runtime ve düşük kopyalı okuma sunar.

- **Projection Runtime:** `CacheProperties`, `ProjectionWriterApplication` ve `VersionedJsonProjectionMaterializer` eklendi.
- **Topoloji ve Okuma:** Native yanıt handle'ları, asenkron GET ve güçlendirilmiş Sentinel/Cluster fencing eklendi.
- **ABI Güncellemesi:** Redis native ABI 5 sürümüne geçti (paketli DLL/SO kullanın); mevcut `RustCache` ve kilitler korundu.
