# java-rust-cache 0.4.0

`java-rust-cache` 0.4.0, kullanılmayan native Redis katmanlarını ayırmamak için `read-only` ve `write-only` modları ekler.

- **Rol Bazlı Kaynak:** `RedisAccessMode` (`reactor.cache.redis.access-mode`), kullanılmayan okuma veya yazma havuzlarını açmaz.
- **Hızlı Sınır Kontrolü:** İzinsiz işlemler JNI öncesi Java'da reddedilir; varsayılan `read-write`, REST 3.4.0 (ABI 6) uyumlu.
