# java-rust-cache 0.7.6

## English

`java-rust-cache` 0.7.6 aligns the standalone cache runtime with `rust-java-rest:4.6.0` and upgrades Glowroot ABI to 4.

- **Telemetry ABI Update:** Targets `rust-java-rest:4.6.0` for optional REST integration and advances Glowroot ABI to 4.
- **Unchanged Contracts:** Public cache APIs, Redis topology, projection contracts, TTLs, and locking remain unchanged.
- **ABI Compatibility:** Ships Windows/Linux binaries (REST 29, Dubbo 7, Redis 6, Glowroot 4); avoid older binaries.

---

## Türkçe

`java-rust-cache` 0.7.6, cache runtime'ını `rust-java-rest:4.6.0` ile hizalar ve Glowroot ABI'yi 4'e yükseltir.

- **Telemetry ABI Uyumu:** İsteğe bağlı REST entegrasyonu için `rust-java-rest:4.6.0` hedeflenir; Glowroot ABI 4 oldu.
- **Korunan Kurallar:** Açık cache API'leri, Redis topolojisi, projeksiyon, TTL ve kilitleme davranışları değişmedi.
- **ABI Uyumu:** Windows ve GLIBC 2.17 Linux binary'leri (REST 29, Dubbo 7, Redis 6, Glowroot 4) içerir.
