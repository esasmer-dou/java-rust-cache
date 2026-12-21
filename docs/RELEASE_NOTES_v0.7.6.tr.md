# java-rust-cache 0.7.6

`java-rust-cache` 0.7.6, cache runtime'ını `rust-java-rest:4.6.0` ile hizalar ve Glowroot ABI'yi 4'e yükseltir.

- **Telemetry ABI Uyumu:** İsteğe bağlı REST entegrasyonu için `rust-java-rest:4.6.0` hedeflenir; Glowroot ABI 4 oldu.
- **Korunan Kurallar:** Açık cache API'leri, Redis topolojisi, projeksiyon, TTL ve kilitleme davranışları değişmedi.
- **ABI Uyumu:** Windows ve GLIBC 2.17 Linux binary'leri (REST 29, Dubbo 7, Redis 6, Glowroot 4) içerir.
