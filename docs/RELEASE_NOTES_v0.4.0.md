# java-rust-cache 0.4.0

## English

`java-rust-cache` 0.4.0 adds `read-only`, `write-only`, and `read-write` access modes to skip unused native Redis planes.

- **Role-Scoped Allocation:** `RedisAccessMode` (`reactor.cache.redis.access-mode`) omits unused read or write pools/state.
- **Fail-Fast Boundary:** Rejects disallowed ops in Java before JNI; defaults `read-write`, pairs REST 3.4.0 (ABI 6).

---

## Türkçe

`java-rust-cache` 0.4.0, kullanılmayan native Redis katmanlarını ayırmamak için `read-only` ve `write-only` modları ekler.

- **Rol Bazlı Kaynak:** `RedisAccessMode` (`reactor.cache.redis.access-mode`), kullanılmayan okuma veya yazma havuzlarını açmaz.
- **Hızlı Sınır Kontrolü:** İzinsiz işlemler JNI öncesi Java'da reddedilir; varsayılan `read-write`, REST 3.4.0 (ABI 6) uyumlu.
