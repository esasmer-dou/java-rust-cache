# java-rust-cache

[English](README.md) | [Türkçe](README.tr.md)

[![Sürüm](https://img.shields.io/badge/release-0.11.0-blue.svg)](https://github.com/esasmer-dou/java-rust-cache/releases/tag/v0.11.0)
[![REST Hattı](https://img.shields.io/badge/rust--java--rest-4.11.0-green.svg)](https://github.com/esasmer-dou/rust-java-rest/releases/tag/v4.11.0)
[![Java](https://img.shields.io/badge/Java-21-orange.svg)](https://adoptium.net/)

**Rust native I/O katmanı üzerine kurulu, reflection kullanmayan minimalist Java 21 Redis istemcisi.**

Jedis, Lettuce, Spring Data Redis veya Netty bağımlılığı yoktur. Önbellek kuralları, projeksiyonlar ve TTL kararları Java'da kalır; RESP2 kodlama, bağlantı havuzları, Sentinel/Cluster yönlendirmesi ve bellek sınırlı I/O Rust tarafından JNI üzerinden yürütülür.

---

## Öne Çıkan Özellikler

- **Ayrı CQRS okuma/yazma düzlemleri:** API servislerinde `access-mode=read-only` (yazma havuzu açılmaz), zamanlanmış yazıcılarda `access-mode=write-only` (okuma havuzu veya HTTP sunucu açılmaz) kullanın.
- **Standalone, Sentinel ve Cluster:** Otomatik primary keşfi, failover yenileme ve `MOVED`/`ASK` slot yönlendirmesi.
- **Sürümlü JSON snapshot ve fenced yayın:** Atomik kilit + fencing token + toplu snapshot yazımı (`0.10.0`'da `snapshot-batch-enabled=true` varsayılan).
- **Native snapshot HTTP aktarımı:** `>= 64 KiB` L1 yanıtları Java `byte[]` kopyası oluşturmadan doğrudan native HTTP tamponuna aktarılır (`0.10.0`'da `native-snapshot-enabled=true` varsayılan).
- **Paketli native ikililer:** Linux x64 (GLIBC 2.17+), Linux ARM64, Windows x64 ve macOS ARM64 dosyaları JAR içinde otomatik gelir.

---

## Hızlı Başlangıç (5 Dakika)

### 1. Maven Bağımlılığını Ekleyin

`rust-java-platform-parent` (`4.11.0`) ile önerilen kurulum:

```xml
<!-- Yalnızca hazır JSON okuyan REST API için -->
<dependency>
  <groupId>com.reactor</groupId>
  <artifactId>rust-java-starter-cache-reader</artifactId>
</dependency>

<!-- Veya DB'den Redis'e snapshot yazan zamanlanmış iş için -->
<dependency>
  <groupId>com.reactor</groupId>
  <artifactId>rust-java-starter-cache-writer</artifactId>
</dependency>
```

Veya doğrudan kütüphaneyi ekleyin:

```xml
<dependency>
  <groupId>com.reactor</groupId>
  <artifactId>java-rust-cache</artifactId>
  <version>0.11.0</version>
</dependency>
```

### 2. Redis Ayarlarını Yapın (`rust-spring.properties`)

```properties
reactor.cache.redis.topology=standalone
reactor.cache.redis.access-mode=read-only
reactor.cache.redis.host=127.0.0.1
reactor.cache.redis.port=6379
reactor.cache.redis.read-connections=4
reactor.cache.redis.max-read-inflight=64
```

### 3. Snapshot Okuyun veya Yazın

```java
RustCacheConfig config = RustCacheConfig.fromProperties();
try (RustCache cache = RustCache.open(config)) {
    byte[] payload = cache.getBytes("customers:v1:42");
    if (payload != null) {
        return RawResponse.json(payload);
    }
}
```

Deklaratif sürümlü projeksiyonlar ve kopyasız HTTP yardımcıları (`CacheResponses.ownedJson(...)`) için [Cache Reader](https://github.com/esasmer-dou/rest-sample-cache-reader) ve [Cache Writer](https://github.com/esasmer-dou/rest-sample-cache-writer) örnek projelerine bakın.

---

## Topoloji Reçeteleri

### Standalone (Yerel / Geliştirme)

```properties
reactor.cache.redis.topology=standalone
reactor.cache.redis.host=127.0.0.1
reactor.cache.redis.port=6379
```

### Redis Sentinel (Yüksek Erişilebilirlik & Failover)

```properties
reactor.cache.redis.topology=sentinel
reactor.cache.redis.nodes=sentinel-1:26379,sentinel-2:26379,sentinel-3:26379
reactor.cache.redis.sentinel.master-name=mymaster
reactor.cache.redis.sentinel.master-check-ms=5000
reactor.cache.redis.password=${REDIS_PASSWORD}
```

### Redis Cluster (Parçalı Slot Dağıtımı)

```properties
reactor.cache.redis.topology=cluster
reactor.cache.redis.nodes=redis-0:6379,redis-1:6379,redis-2:6379
reactor.cache.redis.cluster.max-redirects=5
reactor.cache.redis.topology-refresh-ms=30000
```

---

## Tuning Rehberi

### Reçete 1: Düşük Bellekli REST Okuyucu (`1 CPU / 128 MiB`)

```properties
reactor.cache.redis.access-mode=read-only
reactor.cache.redis.read-connections=2
reactor.cache.redis.max-read-inflight=32
reactor.cache.redis.connect-timeout-ms=1000
reactor.cache.redis.read-timeout-ms=500
reactor.cache.redis.max-response-bytes=2097152
reactor.cache.http.native-snapshot-enabled=true
reactor.cache.http.native-snapshot-min-bytes=65536
```

### Reçete 2: Zamanlanmış DB → Redis Yazıcı

```properties
reactor.cache.redis.access-mode=write-only
reactor.cache.redis.write-connections=2
reactor.cache.redis.max-write-inflight=16
reactor.cache.redis.write-timeout-ms=2000
reactor.cache.redis.snapshot-batch-enabled=true
```

### Reçete 3: Yüksek Throughput Okuyucu API (`2–4 CPU`)

```properties
reactor.cache.redis.access-mode=read-only
reactor.cache.redis.read-connections=8
reactor.cache.redis.max-read-inflight=128
reactor.cache.redis.read-timeout-ms=500
```

### Kubernetes Native Çıkarma Dizini

Salt okunur kök dosya sisteminde çıkarma dizinini bir `emptyDir` alanına yönlendirin:

```yaml
env:
  - name: REACTOR_CACHE_NATIVE_EXTRACT_DIR
    value: /app/.java-rust-cache/native
```

### Temel Ayar Referansı

| Ayar | Varsayılan | Açıklama |
| --- | --- | --- |
| `reactor.cache.redis.topology` | `standalone` | `standalone`, `sentinel` veya `cluster` |
| `reactor.cache.redis.access-mode` | `read-write` | `read-only`, `write-only` veya `read-write` |
| `reactor.cache.redis.read-connections` | `4` | Uç nokta başına maks. okuma bağlantısı |
| `reactor.cache.redis.write-connections` | `2` | Uç nokta başına maks. yazma bağlantısı |
| `reactor.cache.redis.max-read-inflight` | `64` | Sınırlı eşzamanlı okuma sayısı |
| `reactor.cache.redis.max-write-inflight` | `16` | Sınırlı eşzamanlı yazma sayısı |
| `reactor.cache.redis.snapshot-batch-enabled` | `true` | Toplu kilit/fence/veri/işaretçi/açma yazımı |
| `reactor.cache.http.native-snapshot-enabled` | `true` | `>= 64 KiB` L1 yanıtlarında kopyasız native aktarım |

---

## Dokümantasyon ve Örnekler

- [Sürümlü L1 Rehberi](docs/versioned-l1.tr.md) · [Operasyon Rehberi](docs/functional-operations.tr.md) · [Native Uyumluluk](docs/native-availability.tr.md)
- [Sürüm Notları (v0.11.0)](docs/RELEASE_NOTES_v0.11.0.tr.md) · [Değişiklik Kaydı](CHANGELOG.tr.md)
- **Çalışır Örnekler:** [rest-sample-cache-reader](https://github.com/esasmer-dou/rest-sample-cache-reader) · [rest-sample-cache-writer](https://github.com/esasmer-dou/rest-sample-cache-writer)
