# java-rust-cache

[English](README.md) | [Turkish](README.tr.md)

## 0.9.3: Kimlikle Daha Hızlı Okuma

Cache 0.9.3 ile REST/platform 4.8.2 veya 4.9.0 kullanabilirsiniz. Kimlikle okuma
aynı veri sürümünün anahtar önekini yeniden kullanır. Native tampon yaşam döngüsü
düzeltmeleri ve ortak HTTP yanıt yardımcısı bu pakettedir. Projection API'leri,
Redis anahtarları, topolojileri ve varsayılanlar değişmez. [Geçiş ayrıntıları](docs/RELEASE_NOTES_v0.9.3.tr.md).

## 0.9.3 ile Başlayın

İsteğe bağlı sürümlü L1 okuma ve sahipliği izlenen JSON yanıtları eklendi. Desteklenen yollarda Redis tekrarlarını ve Java payload dizilerini azaltır. Snapshot koruması, projection kilitleri ve okuma/yazma ayrımı korunur. Native dosya, belirlenen ana dizine sınırlı bir tamponla çıkarılır.

[Kullanım rehberi](docs/versioned-l1.tr.md) · [Sürüm notları](docs/RELEASE_NOTES_v0.9.3.tr.md)

Yeni kullanım rehberi: [Açık ve sınırlı işlemler](docs/functional-operations.tr.md).

Native paket uyumluluğu: [Native platformlar ve başlangıç uyumluluğu](docs/native-availability.tr.md).

Kullanım rehberi: [İsteğe bağlı sürümlü L1](docs/versioned-l1.tr.md). Bu API'ler
`0.9.0` paketinde bulunur. Mevcut okuyucular değişmez.

İsteğe bağlı REST entegrasyonu: [Herkese açık GET için native edge kuralları](https://github.com/esasmer-dou/rust-java-rest/blob/master/NATIVE_EDGE.tr.md).
Küçük bir okuma istemcisi açıkça seçilir. Java guard'ları kendiliğinden atlanmaz.

`0.9.0` ile public kurallar şu tanımla kaydedilebilir:
`@EnableRustCache(publicEdgePolicies = PublicCatalogHandler.class,
publicEdgeEnabledProperty = "sample.public.edge.enabled")`. Kurulum kodu derlemede
üretilir. Reflection kullanılmaz. Property yalnız başlangıçta okunur; verilmezse
`false` kabul edilir. Bu seçim yapılmayan mevcut annotation'lar önceki başlangıç
kodunu üretir. [Ayrı public katalog örneğini](https://github.com/esasmer-dou/rest-sample-cache-reader/blob/master/docs/public-edge.tr.md)
inceleyin. Bu annotation seçenekleri `0.9.0` paketinde bulunur.

[![Sürüm](https://img.shields.io/badge/sürüm-0.9.3-blue.svg)](https://github.com/esasmer-dou/java-rust-cache/releases/tag/v0.9.3)
[![REST çizgisi](https://img.shields.io/badge/rust--java--rest-4.8.2-green.svg)](https://github.com/esasmer-dou/rust-java-rest/releases/tag/v4.8.2)

`rust-java-rest` ile birlikte çalışmak için hazırlanmış minimum yüzeyli Redis cache istemcisidir.

Bu proje bilinçli olarak Jedis, Lettuce, Spring Data Redis, Netty, runtime reflection veya generic object serialization kullanmaz. Java iş kararını verir. Rust Redis TCP I/O ve RESP encode/decode işini native tarafta yapar.

JAR içinde Windows x64, Linux x64, Linux ARM64 ve macOS ARM64 native dosyaları bulunur. Aynı uygulamada `rust-java-rest` zaten varsa aynı native bridge kullanılır. Yoksa cache kendi paketlediği `rust_hyper` dosyasını çıkarıp yükler. Özel native build kullanmıyorsanız `java.library.path` gerekmez.

## Beş Dakikada Karar Verin

| Process | Access mode | Önerilen API |
| --- | --- | --- |
| Hazır JSON okuyan REST API | `read-only` | Generated projection reader ve native response handle |
| PostgreSQL'den Redis'e yazan scheduler | `write-only` | Projection writer ve fenced snapshot publish |
| Gerçekten hem okuyan hem yazan yönetim aracı | `read-write` | Açık `RustCache` işlemleri |

Normal CQRS yapısında reader ve writer process'lerini ayırın. `read-only`, native write plane açmaz.
`write-only`, native read plane açmaz. Böylece kullanılmayan pool yalnız Java'da kapatılmaz; native
tarafta da oluşturulmaz.

Business kodunda Redis key'lerini elle birleştirmek yerine versioned snapshot ve deklaratif
projection kullanın. Java hangi verinin yayınlanacağına karar verir. RESP, connection, topology
routing ve bounded I/O işlerini Rust yönetir.

Cluster routing için Redis native ABI `2`, Sentinel master yenileme için ABI `3`, fenced snapshot
publish için ABI `4`, async GET ve native JSON response handle için ABI `5`, role göre native
transport plane ayırmak için ABI `6` gerekir. Aynı uygulama
`rust-java-rest` de kullanıyorsa ABI `29` içindeki `rust-java-rest:4.8.2` veya daha yeni sürümü kullanın. Böylece
framework native bridge ile cache library aynı binary sözleşmesini kullanır. Paketlenen provenance
manifesti REST ABI `29`, Dubbo ABI `7`, Redis ABI `6`, Glowroot ABI `6`, tam kaynak revision ve
platform SHA-256 hash'lerini taşır. Eski veya uyumsuz binary startup sırasında reddedilir.

Varsayılan native binary çıkarma dizini:

```text
${user.home}/.java-rust-cache/native/<binary-sha256-prefix>/
```

`0.9.0` sürümünde cache kendi paketlediği native dosyayı yüklerken kaynağı sabit
16 KiB tamponla, bu kullanıcı ana dizini veya yapılandırılmış çıkarma kökü altında geçici bir
dosyaya akış halinde kopyalar. Dosya doğrulanmadan hash adlı dizine yerleştirilmez. Eşleşen mevcut
dosya yeniden kullanılır, geçici dosyalar temizlenir. 64 MiB'ı aşan kaynaklar reddedilir.

Bu çıkarma yolu `java.io.tmpdir` kullanmaz ve dosyanın tamamını Java `byte[]` dizisinde tutmaz.
Yapılandırma adları ve native ABI'ler değişmez. Sınırlı çıkarma tamponları, ölçülmüş bir RSS azalması
iddiası değildir.

Bu dizini `reactor.cache.native.extract-dir` veya `REACTOR_CACHE_NATIVE_EXTRACT_DIR` ile değiştirebilirsiniz. Kubernetes üzerinde bu değeri uygulamanın yazabildiği bir dizine veya `emptyDir` mount altına verin:

```yaml
env:
  - name: REACTOR_CACHE_NATIVE_EXTRACT_DIR
    value: /app/.java-rust-cache/native
```

Native binary dosyasını classpath içine veya JAR içine runtime sırasında yazmaya çalışmayın. Bu alanları read-only runtime artifact olarak düşünün.

## Buradan Başlayın

| Uygulamanız | Başlangıç | Neden? |
| --- | --- | --- |
| REST API hazır JSON okuyor | `rust-java-starter-cache-reader` ve `read-only` | Writer pool'u ve scheduler oluşturulmaz. |
| Zamanlanmış süreç DB read modelini yayınlıyor | `rust-java-starter-cache-writer` ve `write-only` | REST server ve Redis read pool'u oluşturulmaz. |
| Araç gerçekten hem okuyor hem yazıyor | Doğrudan `java-rust-cache` ve `read-write` | İki veri yolu da açık ve sınırlıdır. |

Normal reader/writer mimarisi için
[`rest-sample-cache-reader`](https://github.com/esasmer-dou/rest-sample-cache-reader) ve
[`rest-sample-cache-writer`](https://github.com/esasmer-dou/rest-sample-cache-writer) projelerinden
başlayın.

## İçindekiler

- [Beş dakikada karar](#beş-dakikada-karar-verin)
- [Desteklenen kapsam](#desteklenen-kapsam)
- [Hızlı başlangıç](#kullanım)
- [Sürümlü snapshot](#versioned-json-snapshot-api)
- [Deklaratif projection](#declarative-projection-settings)
- [Konfigürasyon](#configuration)
- [Standalone, Sentinel ve Cluster](#topology-reçeteleri)

## Veri Akışı

```mermaid
flowchart LR
    DB["Veritabanı"] --> W["Java materializer"]
    W -->|"sınırlı native yazma"| R["Redis"]
    R -->|"sınırlı native okuma"| C["Java cache reader"]
    C --> H["Rust HTTP response"]
```

Cache politikası, projection adları, TTL kararı ve iş verisinin dönüşümü Java'da kalır. RESP,
connection, topology yenileme, in-flight sınırı ve native response handle Rust tarafından yönetilir.
Kütüphane hangi iş verisinin cache'e alınacağına karar vermez.

Container notu: Paketlenen Linux binary `manylinux2014/glibc 2.17` tabanı ile uyumludur. CentOS 7+, CentOS 8, UBI 8/9, Ubuntu/Jammy ve Semeru/OpenJ9 gibi glibc tabanlı image'larda çalışması hedeflenir. Kendi native binary'nizi üretirseniz, platformunuzun desteklediği en eski Linux tabanında build alın.

## Desteklenen Kapsam

Bu library şu işleri hedefler:

- Local/dev veya bilinçli kabul edilmiş tek node senaryolar için Redis standalone.
- Master discovery ve failover için Redis Sentinel.
- Slot routing, `MOVED`/`ASK` redirect ve node bazlı connection pool için Redis Cluster.
- RESP2 protokolü.
- `GET`, `MGET`, `SET`, `SET NX`, `DEL`, `EXISTS`, `INCR`, `PEXPIRE`, `PTTL`.
- Ayrı read/write connection pool.
- Ayrı read/write max-in-flight sınırı.
- Bounded response size.

Pub/Sub, Streams, user-defined Lua/Functions, TLS ve generic `Object` cache API bu library'nin dışında bırakıldı. `increment(key, ttlMillis)` tek bir internal Redis script kullanır. Böylece counter ve expiry atomik uygulanır.

Production kuralı: Kritik servisleri tek standalone Redis ile çalıştırmayın. İş birimi cache outage riskini açıkça kabul ediyorsa standalone kullanılabilir. Failover gereken tek primary yapıda Sentinel seçin. Redis tarafında yatay ölçek ve slot dağılımı gerekiyorsa Cluster seçin.

## Kullanım

Maven dependency:

```xml
<dependency>
  <groupId>com.reactor</groupId>
  <artifactId>java-rust-cache</artifactId>
  <version>0.9.3</version>
</dependency>
```

### Native Platform Seçimi

Yükleyici, işletim sistemi ve işlemci mimarisine göre dosyayı seçer:

| Platform | Cache resource yolu |
| --- | --- |
| Windows x64 | `native/windows-x64/rust_hyper-windows-x64.dll` |
| Linux x64 | `native/linux-x64/librust_hyper-linux-x64.so` |
| macOS ARM64 | `native/macos-arm64/librust_hyper-macos-arm64.dylib` |
| Linux ARM64 | `native/linux-arm64/librust_hyper-linux-arm64.so` |

### GitHub Packages Erişimi

`java-rust-cache` GitHub Packages üzerinden yayınlanır. Maven paketi indirebilmek için authenticate olmalıdır. Bu GitHub Packages'ın normal erişim modelidir.

Consumer projenin `pom.xml` dosyasına repository ekleyin:

```xml
<repositories>
  <repository>
    <id>github</id>
    <url>https://maven.pkg.github.com/esasmer-dou/java-rust-cache</url>
  </repository>
</repositories>
```

Sonra `read:packages` yetkili GitHub token değerini Maven `settings.xml` dosyasına ekleyin:

```xml
<servers>
  <server>
    <id>github</id>
    <username>YOUR_GITHUB_USERNAME</username>
    <password>${env.GITHUB_PACKAGES_TOKEN}</password>
  </server>
</servers>
```

Maven çalıştırmadan önce token environment variable olarak verilir:

```powershell
$env:GITHUB_PACKAGES_TOKEN="YOUR_TOKEN_WITH_READ_PACKAGES"
mvn -q dependency:get "-Dartifact=com.reactor:java-rust-cache:0.9.3"
```

`401 Unauthorized` alırsanız önce üç şeyi kontrol edin:

- Token `read:packages` yetkisine sahip mi?
- Environment variable aynı shell içinde görünüyor mu?
- `pom.xml` içindeki repository `<id>` değeri ile `settings.xml` içindeki server `<id>` değeri aynı mı?

Basit kullanım:

```java
import com.reactor.rust.cache.core.RustCache;
import com.reactor.rust.cache.core.RustCaches;
import java.nio.charset.StandardCharsets;

try (RustCache cache = RustCaches.create()) {
    byte[] cached = cache.reader().getBytes("customer:1001");
    if (cached != null) {
        return;
    }

    byte[] payload = "{\"id\":1001}".getBytes(StandardCharsets.UTF_8);
    cache.writer().setBytes("customer:1001", payload, 60_000);
}
```

## Versioned JSON Snapshot API

L1 üzerinden dönen HTTP yanıtlarında `CacheResponses.reply(...)`, `0.10.0` ile büyük
snapshot'ları varsayılan olarak native devreder (29.11.2026 eşli ölçüm, 64 bağlantıda
82 KB yanıt: RPS 0,996, p99 0,967, bellek değişmedi).
`reactor.cache.http.native-snapshot-min-bytes=65536` değerinden küçük yanıtlar
sahipliği izlenen doğrudan tampon kopyasında kalır; koruma, küçük yanıtlardaki ek
handle ve JNI yaşam döngüsü işini önler. Her yanıtta kopya yolunu korumak için
başlangıçta `reactor.cache.http.native-snapshot-enabled=false` ayarlayın. L1 kayıt
boyutu bütçesini payload ile eşleştirin. Java iş mantığı, hata politikası ve HTTP
içeriği değişmez.

Devredilen yanıt, son taşıma referansı bırakılana kadar L1 kaydını ve yanıt byte
bütçesini tutar. TTL dolması veya reader yenilemesi bu verinin üzerine yazamaz.
Devrettiğiniz snapshot'ı kendiniz kapatmayın. Güncel native kaynak kodu, snapshot
ve bütçeyi iç içe iki nesne yerine tek sahiplik nesnesinde tutar. Böylece her
devredilen yanıtta bir native nesne tahsisi kalkar. Bu, belirli bir RSS düşüşü
vaadi değildir; varsayılan kopya yolu değişmez. Bu iç iyileştirme için aynı
kaynaktan üretilmiş native binary gerekir.
Senkron Java handler tamamlanırken istemci bağlantısı kesilirse, teslim edilemeyen
sonuç native handle'ı ve tamponu bırakır. Sonuç kuyruğa verilmişken HTTP isteğinin
iptal edilmesi de bu kapsamdadır. Temizlik için yeni zamanlayıcı veya ek worker
gerekmez.

Kaynak kodda her kilit alımı farklı ve sınırlı uzunlukta bir sahiplik token'ı alır.
JVM için 128 bit rastgele bir önek yalnız bir kez üretilir. Her alımı atomik bir
sıra numarası ayırır. Yenileme işleri her çalışmada ortak rastgele sayı üretecini
beklemez. Redis, kilidi yenilerken veya bırakırken tam sahiplik değerini yine
kontrol eder. TTL, fencing ve birden fazla replica ile çalışma kuralı değişmez.
Açık DB/Redis bağlantıları veya kilitleri olan writer'dan checkpoint almayın.
Bu kaynakları ve yenileme işlerini restore sonrasında başlatın.

`0.9.0` sürümünde kilit TTL'i en az 300 ms olan işler,
aynı kilit yöneticisindeki ortak yenileme görevini kullanır. Kısa snapshot işi
her çalışmada ayrı zamanlayıcı oluşturup iptal etmez. Daha kısa TTL'ler mevcut
iş başına zamanlamayı kullanır. Uzun işin kilidi yenilenir. Yayın sırasında kilit
sahibi ve fencing token'ı yine kontrol edilir. Mevcut yenileme thread'i korunur.
Yeni property, worker veya SQL cache'i eklenmez. İşler arasında kilit tutulmaz.
Refresh API'si değişmez. Güvenli yayın için gereken Redis çağrıları kaldırılmaz.
Ortak zamanlayıcı, yalnız kendi yenileme zamanı gelen kilidi yeniler. Kilit yeni
alındıysa araya gereksiz Redis çağrısı girmez ve yayın bu çağrıyı beklemez.
Uzun işlerde TTL yenilemesi ve fencing kontrolü korunur.

Kaynak kodda, otomatik yenilenecek iş kalmadığında yenileme thread'i 30 saniye
sonra durur. Elle alınmış açık bir `tryAcquire` kilidi bu thread'i açık tutmaz.
Sonraki korumalı iş bu thread'i yeniden başlatır. İş sürerken yenileme zamanlaması
korunur. Uzun TTL kullanılması bunu değiştirmez. Cache kapatıldığında thread de
kapatılır. Yeni property veya executor tanımlamanız gerekmez.
Bu düzenleme boşta kalan thread'i kaldırır. Kesin bir RSS düşüşü vaat etmez ve
Redis kilidinin süresini değiştirmez. Yalnız `tryAcquire` çağırmak, kilidi otomatik
yenilemeyi yine başlatmaz.

**Deneysel native kilit yenileme (kaynak kod).** Varsayılan Java zamanlayıcısıdır.
`-Dreactor.cache.lock.native-renewal=true` ile seçin ve aşağıdaki ayrı snapshot-batch
ayarını da açın. Seçici yalnız JVM property'sidir; ortam değişkeni karşılığı yoktur.
Kilit yöneticisi oluşturulurken okunur; uygulama başlamadan ayarlayın. Varsayılana
dönmek için kaldırın veya `false` yapıp yeniden başlatın. Birbiriyle uyumlu Java ve
native dosyaları kullanın. Redis ABI 6 ve mevcut JNI imzaları değişmez.
Doğruluk kanıtı, performans veya yayın kabulü anlamına gelmez.

Native yenileme yalnız standalone Redis üzerinde, 300 ms ile 24 saat arasında
kilit TTL'i kullanan fenced snapshot-batch işleri içindir; örneğin
`refreshSnapshotWithLock` / `runSnapshotChecked`. Native Redis async runtime'ı,
normal async okuma kullanımıyla önceden başlamış olmalıdır. Yeni runtime
başlatılmaz ve otomatik Java fallback yapılmaz. Yalnız senkron/yazma kullanan
writer varsayılanda kalsın; hazırlık için yapay okuma eklemeyin. Cold runtime,
eksik native destek, uyumsuz topoloji/iş veya geçersiz TTL, iş callback'i
çalışmadan hata verir. Elle `tryAcquire` otomatik yenilemeyi yine başlatmaz.

Process genelinde en çok 128 lease tutulur. Anahtar/sahiplik için tutulan kapasite
toplam 64 KiB, tek lease için birlikte 2 KiB ile sınırlıdır. Bunlar RSS sınırı
değildir. Mevcut write connection/in-flight bütçeleri kullanılır; ayrı bağlantı
veya Java timer'ı ayrılmaz. Kapasite, iletişim veya sahiplik hatası lease'i kalıcı
olarak geçersiz kılar; iş yeniden alınmaz, otomatik retry/replay yapılmaz.
Commit/release öncesinde yenilemenin durduğu doğrulanır; sahiplik ve fencing
kontrolleri korunur. Drain onaylanmadıysa commit başarılı sayılmamalıdır.

Yeni iş kabulünü durdurun; Java scheduler'ını boşalttıktan sonra kilitleri/cache'i
ve bağımlı kaynakları kapatın. Scheduler drain zaman aşımında callback kaynakları
açık kalmalıdır. Native async completion callback'leri tek Redis worker'ında
inline çalışır; bloklanmamalıdır. Renewal extension sürüm 2 ile (Redis ABI yine 6)
bu runtime'dan senkron native renewal start/stop, lease commit/close ve
cache/manager close, kontrol durumu değiştirilmeden reddedilir. Client, lease
handle ve bekleyen işlemler korunur; dış sahip uygulama/shutdown thread'inden
yeniden kapatabilir. Otomatik executor oluşturulmaz veya seçilmez. Kimlik kontrolü
başka Tokio runtime'larını reddetmez. Dış thread'de tek lease stop için drain
sınırı 5 saniyedir. Native client close, lease'ler arasında tek süreyi paylaşır;
Java yöneticisi ise lease'leri tek tek kapatır. Toplam shutdown için 5 saniye
garantisi yoktur. Native Redis runtime'ı idle/client close sonrası process boyunca
kalır; yukarıdaki 30 saniyelik Java thread retirement bu runtime'ı durdurmaz.

Native snapshot birleştirme `0.9.0` ile geldi; `0.10.0` ile varsayılan olarak
açıktır (29.11.2026 canlı yazıcı altında eşli okuyucu ölçümü: gerileme yok).
Kapatmak için `reactor.cache.redis.snapshot-batch-enabled=false` veya
`REACTOR_CACHE_REDIS_SNAPSHOT_BATCH_ENABLED=false` kullanın.
`refreshSnapshotWithLock` ve üretilen projection materializer'ları, uygun native
dosya varsa standalone/Sentinel üzerinde bu yolu kullanır. Küçük yenileme için
kilit, token, veri, sürüm ve kilit bırakma ayrı ayrı gönderilmez. İki yazma çağrısı
yeterlidir. Son yayın hem Redis'teki kilit sahibini hem fencing token'ı kontrol
eder. Büyük token'lar Lua'nın sayı hassasiyetine bağlı kalmadan karşılaştırılır.
Veri yazımı başarısızsa aktif sürüm ilerletilmez. Partiler sınırlı kalır.
Cluster ve eski uyumlu native dosyalar mevcut uygulamayı kullanır. Redis ABI 6
ve mevcut JNI imzaları değişmez. Yeni yol için birlikte üretilmiş native dosyayı
kullanın. Bu açıklama, eski yayınlanmış pakette özelliğin bulunduğu veya her
ortamda aynı gecikmenin elde edileceği anlamına gelmez.

Güncel kaynak kodda, Rust'ın tuttuğu snapshot partisi için 1 MiB sınır bulunur.
Anahtarın ve payload'ın ayrılmış kapasitesi bu hesaba girer. Her kayıt için
64 byte ek pay ayrılır. Kayıt sayısı sınırı, partiyi daha erken gönderebilir.
Sınıra sığmayan `byte[]` kayıt, payload Rust'a kopyalanmadan reddedilir.
Callback içinde hatayı yakalasanız bile bu yenileme başarısız sayılır.
Önceki tamamlanmış sürüm aktif kalır. Kilit bırakılır. Daha önce gönderilmiş
eksik sürüm verisi yayımlanmaz ve kendi TTL süresi dolunca silinir.

Güncel kaynakta dolu native parti, kayıt sayısı veya byte sınırına ulaşınca
gönderilir. Yalnız son eksik parti, aktif sürüm işaretçisiyle birlikte atomik
yayımlanır. Örneğin `batchSize=64` ve 128 küçük kayıt için dört yazma çağrısı
gerekir: kilidi almak, iki dolu partiyi göndermek ve işaretçiyi yayımlamak.
Bu sayı, scriptleri hazır standalone Redis içindir. Kilit yenileme veya iletişim
hatası içermez. Kayıt sayısı ve byte sınırı büyümez.

Önceki partiler, sürümlü anahtarları yayın öncesinde yazabilir. Aktif sürümü
gösteren işaretçi, yalnız kilit ve token kontrolüyle yapılan yayın başarılı olursa değişir.
Okuyucu yalnız yayımlanmış snapshot'ı okumalıdır; tamamlanmamış sürümü okumamalıdır.
Üretici hata verirse bekleyen veri atılır. Yazılmış ama yayımlanmamış anahtarlar
kendi TTL süresi dolunca silinir. Sonucu belirsiz kalan yazma işlemi kendiliğinden
tekrarlanmaz. Bu değişiklik, güncel kaynaktan derlenen native dosya gerektirir.
Önceden yayımlanmış paketin davranışını değiştirmez.

Bu sınır, her çağrıda 1 MiB bellek ayrıldığı anlamına gelmez. Toplam RSS sınırı da
değildir. Java girdisi, geçici kodlama alanı, Redis iletişimi ve eş zamanlı işler
ayrı bellek kullanır. Tek kayıt sınıra sığmıyorsa kaydı küçültün veya veriyi ayrı
projection'lara bölün. Varsayılan yol, Java API'si ve Redis ABI 6 değişmez.
Bu koruma, güncel kaynaktan derlenmiş native dosya gerektirir. Henüz yeni bir
sürüm olarak yayımlanmamıştır.

Güncel kaynakta her başarılı Redis `SET` yanıtı için geçici heap alanı ayrılmaz.
Snapshot anahtarları, son byte uzunluğuna göre baştan kapasite ayırır.
Yeni property veya Java API'si gerekmez. Hata yanıtları, toplam yanıt boyutu sınırı
ve yazma işlemini kendiliğinden tekrarlamama kuralı korunur. Bunlar iç bellek
tahsislerini azaltır. Uygulamanın RSS değerinin mutlaka düşeceği anlamına gelmez.

Bu yol şu senaryo için doğru seçimdir:

- Bir writer process JSON veriyi önceden hazırlar.
- Bir veya daha fazla REST pod bu JSON'u Redis'ten okur.
- REST pod DTO graph kurmadan `RawResponse` veya byte tabanlı response döner.

Reader örneği:

```java
try (RustCache cache = RustCaches.create()) {
    var reader = cache.versionedJsonReader(
            "crm.customer",
            500
    );

    var result = reader.getById(1001);
    if (result.hit()) {
        byte[] json = result.bytes();
        // rust-java-rest handler içinde RawResponse.json(json) dönebilirsiniz.
    }
}
```

Writer örneği:

```java
try (RustCache cache = RustCaches.create()) {
    var writer = cache.versionedJsonWriter(
            "crm.customer",
            128
    );

    writer.refreshSnapshotWithLock("crm.customer.refresh", 300_000, 600_000, snapshot -> {
        snapshot.putById(1001, "{\"id\":1001}".getBytes(StandardCharsets.UTF_8));
        snapshot.putIndex("customer-no", "CUST-1001", "{\"id\":1001}".getBytes(StandardCharsets.UTF_8));
    });
}
```

Varsayılan tuning değerleri konservatiftir:

| Ayar | Varsayılan | Ne işe yarar? |
| --- | ---: | --- |
| `versionCacheMillis` | `1000` | Reader'ın `namespace:current` pointer değerini Java memory içinde ne kadar tutacağını belirler. Daha hızlı publish görünürlüğü için düşürün. Çok sıcak read endpoint için artırabilirsiniz. |
| `batchSize` | `256` | Writer'ın Redis'e bir batch içinde kaç key göndereceğini belirler. Memory öncelikli podlarda düşürün. Redis latency düşük ve writer yavaşsa dikkatli artırın. |

Versioned API key parçaları delimiter-safe üretilir. `:` ve non-ASCII/control byte değerleri percent-encode edilir. Her key parçası 256 UTF-8 byte ile sınırlıdır. Writer ve reader aynı namespace değerini kullanmalıdır. Internal Redis key'leri uygulama kodunda elle üretmeyin.

## Paket Yapısı

| Package | Amaç |
| --- | --- |
| `com.reactor.rust.cache.core` | Ana client, factory ve cache exception. |
| `com.reactor.rust.cache.config` | Runtime config ve property/env binding. |
| `com.reactor.rust.cache.api` | Read/write contract ve cache read result modeli. |
| `com.reactor.rust.cache.lock` | Scheduled writer için Redis-backed bounded lock. |
| `com.reactor.rust.cache.versioned` | Versioned JSON snapshot reader/writer API. |
| `com.reactor.rust.cache.projection` | Reader/writer sample için declarative projection ayarları. Namespace, TTL, interval ve lock name burada çözülür. |
| `com.reactor.rust.cache.scheduler` | Projection refresh scheduler ve sonuç modeli. |
| `com.reactor.rust.cache.json` | Low-allocation explicit JSON builder için küçük base class. |
| `com.reactor.rust.cache.jdbc` | Writer-side database read için opsiyonel JDBC/Hikari helper sınıfları. |
| `com.reactor.rust.cache.internal.nativebridge` | Rust Redis data plane için JNI bridge. Internal kabul edin. |

## Declarative Projection Settings

Bir uygulama birden fazla Redis projection yazıyor, başka bir uygulama aynı projection listesini okuyorsa `com.reactor.rust.cache.projection` kullanın. Library property override, namespace, writer interval, lock name ve güvenli TTL değerlerini çözer. Business dönüşüm kodu yine uygulamanızda kalır.

Writer process örneği:

```java
public final class CacheWriterApplication {
    public static void main(String[] args) {
        ProjectionWriterApplication.runCache(
                "cache-writer.properties",
                "sample.writer",
                PostgresRepository::open,
                CustomerMaterializer::new);
    }
}
```

İlk factory, yönetilen business kaynağını oluşturur. Library, scheduler ve native cache kapandıktan
sonra bu kaynağı kapatır. İkinci factory refresher'ı oluşturur:

```java
final class CustomerMaterializer implements ProjectionRefreshScheduler.ProjectionRefresher {
    CustomerMaterializer(PostgresRepository repository, RustCache cache, CacheProperties properties) {
        // SQL ve JSON dönüşüm kararları burada açık kalır.
    }
}
```

Dört parametreli launcher, resource lifecycle boilerplate kodunu kaldırır. Reflection kullanmaz.
Projection refresh hot path'ini değiştirmez.

REST cache reader örneği:

```java
@EnableRustCache
@ReactorApplication(scanBasePackages = "com.example.cache")
public final class CacheReaderApplication {
    public static void main(String[] args) {
        RestApplication.run(CacheReaderApplication.class, args);
    }
}

@GenerateProjectionReader(rootPrefix = "sample.cache.customer", restBean = true)
interface CustomerCacheReads {
    @ProjectionIdRead(projection = "detail")
    CacheReadResult customer(long id);

    @ProjectionIndexRead(projection = "segment", index = "segment")
    CacheReadResult bySegment(String segment);
}
```

`@EnableRustCache` tek bir managed native cache bean'i üretir. `@GenerateProjectionReader`, bound
reader implementasyonunu üretir. Projection ve index adları başlangıçta bir kez çözülür.
### JNI Worker'ı Bekletmeden Okuma (Güncel Kaynak)

Redis yanıtı beklenirken JNI worker başka isteğe geçebilsin istiyorsanız dönüş tipini
`CompletionStage<CacheReadResult>` seçin. Üretilen reader mevcut, sınırlı Rust Redis
runtime'ını kullanır. Ek bir Java executor gerekmez.

```java
@GenerateProjectionReader(rootPrefix = "sample.cache.customer", restBean = true)
interface CustomerCacheReads {
    @ProjectionIdRead(projection = "detail")
    java.util.concurrent.CompletionStage<CacheReadResult> customer(long id);

    @ProjectionIndexRead(projection = "segment", index = "segment")
    java.util.concurrent.CompletionStage<CacheReadResult> bySegment(String segment);
}
```

Handler doğrudan stage döndürmelidir. `join()` veya `get()` çağırmayın; bunlar
beklemeyi yeniden Java thread'ine taşır. Tamamlanma fonksiyonlarını kısa tutun.
Redis sonucunu işleyen thread üzerinde bloklayan DB çağrısı veya ağır JSON dönüşümü
yapmayın. Native eşzamanlı işlem sınırları ve timeout'lar geçerlidir. Hata, stage
üzerinden iletilir; arka planda senkron yola geçilmez. Mevcut senkron metotlar
korunur. Bağlanmış reader'larda `getByIdAsync`, `getMetaAsync`; bağlanmış index'te
`getAsync` kullanılabilir.

Bu, açık bir API seçimidir. Profil varsayılanı veya hızlanma garantisi değildir.
Bir CPU ile yapılan sample HTTP karşılaştırması RPS, p99 ve bellek sınırlarını
geçmedi. Bu nedenle sample handler'ları senkron kaldı. Async okuma, completion
stage nesneleri üretir. Callback teslimini güvenceye almak için ortak bir Java
timeout zamanlayıcısı da kullanır. Redis I/O ve kendi timeout'u ayrı Rust
runtime'ında yürür. Production rotasını değiştirmeden önce HTTP akışının tamamını
aynı CPU ve bellek sınırlarıyla ölçün.

L1 açıksa bu sonuç API'si güvenli bir byte dizisi kopyası döndürür. İptal edilen
stage üzerinden native snapshot sahipliği devretmez. Sahiplik devri gerekiyorsa
mevcut açık snapshot API'sini kullanın. Bu kaynak değişikliği yayımlanmış `0.9.2`
paketinde bulunmaz. Yeni reader üretimini içeren uyumlu bir derleme gerekir.

Reader kontratı başka bir interface'teki generic olmayan annotation'lı metotları miras alabilir.
Default yardımcı metotlar olduğu gibi kalır. Generic reader kontratı, boş prefix veya geçersiz
generated class adı varsa build durur. Runtime reflection fallback kullanılmaz.

Builder yalnızca ileri scheduler ayarları için kullanılmalıdır. Basit launcher da shutdown, başlangıç
hatasında geri alma, property yükleme, sınırlı scheduler thread'leri ve kaynak yönetimini korur.

Reader örneği:

```java
List<CacheReaderProjectionSettings> projections =
        CacheReaderProjectionSettings.resolveAll(properties, "sample.cache.customer");

VersionedJsonProjectionReaders readers = VersionedJsonProjectionReaders.create(
        cache, projections, properties.getLong("sample.cache.customer.version-cache-ms"));

VersionedJsonProjectionReaders.BoundProjection details =
        readers.bind(CustomerProjection.DETAIL);
VersionedJsonProjectionReaders.BoundIndex customerNumber =
        details.bind(CustomerProjectionIndex.CUSTOMER_NO);

CacheReadResult customer = details.getById(customerId);
CacheReadResult byNumber = customerNumber.get("CUST-1001");
```

Ortak enum'lar `Supplier<String>` uygular. Bu nedenle model artifact'i cache library'ye bağımlı
olmaz. Projection ve index bağlantılarını uygulama başlarken bir kez kurun. Bound nesneler seçilen native
cache reader'ı doğrudan çağırır. Her istekte projection registry araması tekrarlanmaz.

REST endpoint'inde cache hazırlığı ile gerçek business miss sonucunu ayırın:

```java
return CacheResponses.json(
        customerService.find(customerId),
        CacheResponsePolicy.production("customer_not_found"));
```

Snapshot hazırsa fakat müşteri yoksa `404` döner. Writer henüz snapshot publish etmediyse `503`
döner. Miss ve hazırlık davranışı uygulama kodunda açıkça görülsün diye `CacheResponsePolicy`
değerini doğrudan verin.

Classpath varsayılanları, `reactor.config.file` overlay dosyaları, ortam değişkenleri ve `-D` system
property değerleri için `CacheProperties` kullanın. Config başka bir kaynaktan geliyorsa
`ProjectionPropertySource` implement edin.

```java
public final class AppProperties implements ProjectionPropertySource {
    public String get(String key) { return requiredProperty(key); }
    public String getOptional(String key) { return optionalProperty(key); }
    public String getRuntimeOverride(String key) { return System.getProperty(key); }
    public String getFileOptional(String key) { return filePropertyOrNull(key); }
}
```

BEST: Tekrar eden config parse kodunu library'ye bırakın. JSON şekli, SQL, cache key tasarımı ve business kararları uygulamada açık kalsın.

ANTI-PATTERN: DTO class adından Redis key tahmin eden generic reflection mapper yazmak. Bu hem allocation üretir hem de runtime davranışını görünmez yapar.

### Ortak HTTP Yanıt Politikası

`CacheResponses.reply` için cache `0.9.3` ve REST/platform `4.8.2` veya `4.9.0` kullanabilirsiniz.
annotation'ları backend seçimine göre `CacheReadValue` veya açık `CacheReadSnapshot` döndürebilir.
Reader kontratına yeni annotation ya da HTTP dönüş tipi eklemek gerekmez:

```java
@GenerateProjectionReader(rootPrefix = "sample.cache.customer", restBean = true, allowL1 = true)
interface CustomerReads {
    @ProjectionIdRead(projection = "detail")
    CacheReadValue customer(long id);
}

// Handler gövdesi: sahipliği devredin; dönen snapshot'ı burada kapatmayın.
return CacheResponses.reply(reads.customer(customerId), "customer_not_found", "cache_not_ready");
```

`reactor.cache.http.problem-details` başlangıçta seçilir; varsayılanı `false`'tur. Üç argümanlı
yardımcı bu politikayı kullanır: `false`, eski JSON hatalarını korur (miss ve not-ready/stale için
`404`); `true`, ortak hataları seçer (miss için `404`, not-ready/stale için `503`, stale hit'te
`X-Cache-Stale`). Açık `reply(value, missCode, notReadyCode, commonErrors)` overload'u,
mevcut boolean seçimini koruyan çağıranlar için politikayı geçersiz kılar; `true`, eski JSON'u değil
ortak hataları seçer. `sample.errors.common-contract` uygulama anahtarıdır; core için takma ad değildir.
Mevcut açık `CacheResponsePolicy.production(...)`, miss ile hazırlık durumunu bağımsız olarak ayırır.

Üretilen ID/index/meta metotları Value/Snapshot sahipliğini değiştirmeden döndürür; body'yi kapatmaz
veya yeni bir payload'a dönüştürmez. Redis seçilen Value okumaları raw-result yolunda kalır. L1 hit,
off-heap slab'dan yanıt buffer'ına ara Java payload `byte[]` üretmeden yazılır. Managed yanıt, buffer
yeniden yazımında owner'ı korur; başarı, exception veya iptalde bırakır. Bu okuma yolunda reflection
yoktur; HTTP yanıt byte'ları otomatik cache'lenmez. `allowL1=true` yalnız yapılandırılmış L1'e izin
verir; max-entries yoksa veya sıfırsa Redis-only kalır. Yapılandırılmış slab, process başına sınırlı
native bellek kullanır. Bu yardımcı yeni L1 varsayılanı veya yeni ABI eklemez.

#### Native Beklemeli HTTP Okumaları (Yalnız Güncel Kaynak)

Güncel kaynak, üretilen ID ve indeks okumalarında `DeferredCacheRead` tipini de
destekler. Bu yol, `CompletionStage<CacheReadResult>` yolundan ayrıdır. Java
handler okumayı ve hata politikasını seçer. Rust, snapshot sürümünü çözer ve
veri GET yanıtını bekler. Gövdeyi Java payload dizisi veya Java completion
callback'i üretmeden HTTP'ye verir. Her iki Redis beklemesinde de JNI worker serbesttir.

```java
// Üretilen reader kontratı:
@ProjectionIdRead(projection = "detail")
DeferredCacheRead customerDeferred(long id);

// Controller alanı: bu politikayı her istekte değil, başlangıçta oluşturun.
private final CacheResponses.DeferredPolicy replies = CacheResponses.deferred(
        "customer_not_found", "cache_not_ready", false);

// Controller metot gövdesi:
return replies.reply(reads.customerDeferred(customerId));
```

Reader kontratında `com.reactor.rust.cache.api.DeferredCacheRead` kullanın.
Bunlar reader ve controller için ayrı parçalardır. Tek sınıfa konmaz.
`false` değerini doğrudan kopyalamak yerine mevcut hata politikası seçiminizi
koruyun. Politika, ortak hata gövdelerini başlangıçta kaydeder. Her okuma tek
kullanımlıktır. Sonucu `reply` metoduna bir kez verin. Göndermeden vazgeçerseniz
kapatın. Gönderilen gövdenin sahibi HTTP yaşam döngüsüdür. Bağlantı kapanınca
veya süre dolunca kaynaklar bırakılır. L1 hit mevcut sahiplik yolunda kalır.
Bu API, L1'i kendiliğinden açmaz.

Deferred ve public async okumalar aynı sınırlı bağlantı havuzunu ve aktif istek
sınırını paylaşır. Doğrudan key ile okumada tek sunucu için hazır bir bağlantı varsa JNI, GET komutunu
beklemeden bir kez göndermeyi dener. Havuz iznini, soketin hazır olmasını veya
Redis yanıtını beklemez. Havuz meşgulse mevcut sınırlı async bekleme yolu kullanılır.
Kalan yazma, yeni bağlantı kurulumu ve yanıt okuma işlemleri Rust HTTP future'ı
içinde beklenir. Boştaki soket, yalnız farklı bir çalışma döngüsüne
geçtiğinde o döngünün I/O sürücüsüne kaydedilir. Aynı döngüde tekrar kullanılırken
yeniden kayıt gerekmez. Açık bağlantıyla okuma için ek görev,
actor kuyruğu, Java callback'i veya ikinci soket havuzu gerekmez. RESP çözümlemesini
HTTP future'ı ilerletir. Bu yol, büyük payload'lar için ayrı CPU yürütücüsü değildir.
Yanıt boyutu ve toplam byte bütçesi korunur. İptalde aktif istek izni bırakılır.
Tamamlanmamış soket havuza dönmez; kapatılır. Yalnız tamamı tüketilen yanıttan
sonra bağlantı tekrar kullanılır. HTTP kapanınca diğer Redis çağrılarının havuzu
kapanmaz. Boştaki soketler yeni HTTP döngüsüne veya public async Redis döngüsüne
aktarılabilir. Aktarım sırasında okunmamış RESP verisi varsa veri atılmaz;
bağlantı reddedilip kapatılır. Sentinel/Cluster mevcut ayrı yürütücü yolunu korur.
Snapshot okumaları ilk kullanımda kaydedilen bir native plan kullanır. Her Redis
client en fazla 256 farklı plan tutar. Client kapanınca planlar bırakılır.
Mevcut sürüm önbelleği süresi, metadata yenileme sıklığını belirlemeye devam eder.
Senkron okumadaki gibi, çağrı başında seçilen snapshot o okumaya bağlı kalır.
Metadata yenileme süresinin dolması, gönderilmiş GET'i iptal etmez ve sağlam
bağlantıyı kapatmaz. Sonraki okumalar güncel sürümü kontrol eder. Veri yaşı sınırı
ayrıdır. Gövde okunmadan önce ve okunduktan sonra kontrol edilir.
Aynı anda gelen yenilemeler tek işlemde birleşir. `invalidateVersionCache()`
native planı da geçersiz kılar. Önceden başlamış bir yenileme eski sürümü yeniden
yayımlayamaz. Eksik metadata önbelleğe alınmaz. Veri yaşı, stale yanıt politikası,
key kodlama ve hata gövdeleri korunur. Senkron ve public async API'lerin mevcut
davranışı değişmez.

Bu yol için güncel cache, REST ve native kaynaklar birlikte kullanılmalıdır.
Yayımlanmış cache `0.9.2` paketinde ve onun native binary'sinde bulunmaz.
Mevcut JNI imzaları ve ABI numaraları değişmedi. Ancak yeni native export'lar
gerekir. Yeni derlenen çağıran kodu eski SO/DLL ile birleştirmeyin. Eşit kaynaklı
p99 kabulü açık olduğu için sample'ın senkron varsayılanı korunur. Otomatik
fallback yoktur. Async kullanımın her iş yükünü hızlandırdığı iddia edilmez.

## Writer-Side Boilerplate Helpers

`java-rust-cache`, cache process'leri için küçük helper sınıflar da taşır. Bunlar bilinçli olarak açık tutulur:

- `CacheProperties`: Reader ve writer için aynı property öncelik sırasını uygular.
- `ProjectionWriterApplication`: Scheduler başlangıcını, run-once modunu, shutdown hook'u, startup
  rollback işlemini ve kaynak kapatmayı yönetir.
- `VersionedJsonProjectionMaterializer`: Açık projection adlarını business writer'lara bağlar ve
  fenced lock akışını yönetir.
- `VersionedJsonProjectionReaders`: İsimlendirilmiş reader registry'sini ve kontrollü not-ready
  sonucunu yönetir.
- `BoundProjection` ve `BoundIndex`: Projection adlarını başlangıçta bir kez çözer. Request yolundaki
  registry aramasını kaldırır.
- `ProjectionRefreshScheduler`: Projection schedule, run-once mode, Redis lock sonucu loglama ve TTL/config uyarılarını yönetir.
- `JsonWriter`: UTF-8 JSON escaping ve primitive field helper sağlar. Domain JSON alanlarına uygulama karar verir.
- `JdbcRepository`: `DataSource` etrafında connection/query/page/lifecycle boilerplate kodunu azaltır.
  Gruplanmış snapshot genellikle küçük sonuç sınırını aşıyorsa repository içinde bir kez
  `GroupQuery.cursor(sql)` tanımlayın. Ön kontrol sorgusu çalışmaz. Tek SELECT açılır ve
  satırlar sınırlı parçalarla alınır. Küçük sonuç yolu için
  `GroupQuery.bounded(sql, probeRows, orderBy)` kullanılmaya devam eder.
  İki yol da grup/satır sınırlarını ve callback ömrünü korur. Tüketilen callback tekrarlanmaz.
  Cursor transaction'ı kapanış gerektirir. Daha az SELECT, tek başına daha düşük RSS veya gecikme garantisi değildir.
- `HikariDataSources`: `sample.db.*` benzeri property'lerden Hikari pool oluşturabilir. Hikari opsiyonel dependency'dir. Reader-only servislerin Hikari yüklemesi gerekmez.

Örnek:

```java
@GenerateProjectionRegistry(CustomerProjection.class)
final class CustomerMaterializer {
    private final VersionedJsonProjectionMaterializer materializer;

    CustomerMaterializer(RustCache cache, CacheProperties properties) {
        materializer = CustomerMaterializerProjectionRegistry.create(
                this, cache, properties, "sample.writer");
    }

    SnapshotResult writeDetail(ProjectionTarget target) { /* iş dönüşümü */ }
    SnapshotResult writeCampaign(ProjectionTarget target) { /* iş dönüşümü */ }
}
```

Generated registry her enum değerini derleme sırasında doğrular. Doğrudan method reference üretir.
Refresh sırasında reflection veya projection adı parse işlemi çalışmaz.

Processor'ı yalnız build path'e ekleyin:

```xml
<path>
  <groupId>com.reactor</groupId>
  <artifactId>java-rust-cache</artifactId>
  <version>0.9.3</version>
  <classifier>codegen</classifier>
</path>
```

Codegen JAR processor'ları otomatik bulur. Her uygulama POM'una processor sınıf adlarını yazmanız
gerekmez. Release build, processor sınıflarının ve processor service metadata'sının runtime JAR
içinde olmadığını doğrular.

BEST: Lifecycle boilerplate kodunu library'ye bırakın. SQL, row mapping, JSON shape ve cache key business kararlarını uygulama kodunda açık tutun.

## Configuration

### UTF-8 Writer Davranışı

Byte tabanlı JSON writer, art arda gelen normal metni tek aralık olarak kopyalar.
Her alan için geçici `String` veya `char[]` oluşturmaz. Türkçe karakterler, surrogate
çiftleri, tırnak ve kontrol karakterleri UTF-8 ve JSON kaçış kurallarıyla yazılır.
Buffer boyut sınırı ve sıfırlama davranışı korunur. Yeni property, thread, cache
veya thread başına kalıcı buffer eklenmez. Ayrı ve isteğe bağlı SWAR writer bu
değişiklikle açılmaz. Encode maliyetinin azalması; DB, Redis kilidi, yayın işlemi
ve JVM derleme süresinin refresh işinden kalktığı anlamına gelmez.

Sabit JSON yapısını yazarken alt sınıfta
`literal("{\"customer\":{")` ile bir `static final JsonLiteral` alanı
hazırlayabilirsiniz. Yazmak için `appendTo(out)` çağırın. Hazırlanan metin en
fazla 16 KiB olabilir. Bu yolu yalnız güvenilir, sabit JSON parçaları için
kullanın. Uygulama değerlerini `JsonField.string(...)` veya `quote(...)` ile
yazın. Böylece kullanıcı girdisindeki tırnaklar doğru kaçışla yazılır. Yeni
property, worker veya thread başına kalıcı buffer gerekmez.

Cursor okumasında kayıt sayısı ancak sonunda belli oluyorsa
`out.reserveNonNegativeInt()` ile sıfır için yer ayırın. JSON tamamlanınca
`out.toByteArrayWithNonNegativeInt(offset, count)` çağırın. Bu metot, ara diziyi
önce kaydırmadan bağımsız sonuç dizisini oluşturur. Sıfır kopya değildir; son
`byte[]` ve mevcut çıktı boyut sınırı korunur. Eski append, backpatch ve
`toByteArray()` metotlarının davranışı değişmez.

Tüm key'ler Java system property, environment variable veya `Properties` object üzerinden verilebilir.

| Property | Env | Varsayılan |
| --- | --- | --- |
| `reactor.cache.redis.topology` | `REACTOR_CACHE_REDIS_TOPOLOGY` | `standalone` |
| `reactor.cache.redis.access-mode` | `REACTOR_CACHE_REDIS_ACCESS_MODE` | `read-write` |
| `reactor.cache.redis.nodes` | `REACTOR_CACHE_REDIS_NODES` | boş |
| `reactor.cache.redis.sentinel.master-name` | `REACTOR_CACHE_REDIS_SENTINEL_MASTER_NAME` | boş |
| `reactor.cache.redis.sentinel.username` | `REACTOR_CACHE_REDIS_SENTINEL_USERNAME` | boş |
| `reactor.cache.redis.sentinel.password` | `REACTOR_CACHE_REDIS_SENTINEL_PASSWORD` | boş |
| `reactor.cache.redis.sentinel.master-check-ms` | `REACTOR_CACHE_REDIS_SENTINEL_MASTER_CHECK_MS` | `1000` |
| `reactor.cache.redis.cluster.max-redirects` | `REACTOR_CACHE_REDIS_CLUSTER_MAX_REDIRECTS` | `5` |
| `reactor.cache.redis.topology-refresh-ms` | `REACTOR_CACHE_REDIS_TOPOLOGY_REFRESH_MS` | `30000` |
| `reactor.cache.redis.host` | `REACTOR_CACHE_REDIS_HOST` | `127.0.0.1` |
| `reactor.cache.redis.port` | `REACTOR_CACHE_REDIS_PORT` | `6379` |
| `reactor.cache.redis.username` | `REACTOR_CACHE_REDIS_USERNAME` | boş |
| `reactor.cache.redis.password` | `REACTOR_CACHE_REDIS_PASSWORD` | boş |
| `reactor.cache.redis.database` | `REACTOR_CACHE_REDIS_DATABASE` | `0` |
| `reactor.cache.redis.connect-timeout-ms` | `REACTOR_CACHE_REDIS_CONNECT_TIMEOUT_MS` | `500` |
| `reactor.cache.redis.read-timeout-ms` | `REACTOR_CACHE_REDIS_READ_TIMEOUT_MS` | `500` |
| `reactor.cache.redis.write-timeout-ms` | `REACTOR_CACHE_REDIS_WRITE_TIMEOUT_MS` | `500` |
| `reactor.cache.redis.read-connections` | `REACTOR_CACHE_REDIS_READ_CONNECTIONS` | `4` |
| `reactor.cache.redis.write-connections` | `REACTOR_CACHE_REDIS_WRITE_CONNECTIONS` | `2` |
| `reactor.cache.redis.max-read-inflight` | `REACTOR_CACHE_REDIS_MAX_READ_INFLIGHT` | `128` |
| `reactor.cache.redis.max-write-inflight` | `REACTOR_CACHE_REDIS_MAX_WRITE_INFLIGHT` | `64` |
| `reactor.cache.redis.max-response-bytes` | `REACTOR_CACHE_REDIS_MAX_RESPONSE_BYTES` | `1048576` |
| `reactor.cache.native.extract-dir` | `REACTOR_CACHE_NATIVE_EXTRACT_DIR` | `${user.home}/.java-rust-cache/native` |

Process rolünü açıkça seçin:

```properties
# REST cache reader: native write pool açılmaz. Write çağrısı JNI'ye ulaşmadan reddedilir.
reactor.cache.redis.access-mode=read-only

# Scheduled materializer: native read pool açılmaz. Read çağrısı JNI'ye ulaşmadan reddedilir.
# reactor.cache.redis.access-mode=write-only
```

Tek process gerçekten hem okuyor hem yazıyorsa `read-write` kullanın. Access mode native client
oluşturulurken sabitlenir. Runtime sırasında genişletilmez. `read_capable_clients` ve
`write_capable_clients` metrikleri kullanılmayan plane'in açılmadığını gösterir. Bu ayarın temel
kazancı yanlış write işlemini ve yük altında gereksiz connection/in-flight büyümesini engellemektir.
Boşta duran kullanılmamış pool'un RSS maliyeti zaten çok küçüktür.

## Topology Reçeteleri

Standalone çoğunlukla local development için uygundur:

```properties
reactor.cache.redis.topology=standalone
reactor.cache.redis.host=127.0.0.1
reactor.cache.redis.port=6379
```

Sentinel, Redis tarafında tek writable primary ve replica yapısı varsa doğru seçimdir. Library Sentinel'den güncel master bilgisini alır, native TCP pool'ları o master'a açar, socket error veya `READONLY` cevabı sonrası discovery bilgisini yeniler:

```properties
reactor.cache.redis.topology=sentinel
reactor.cache.redis.nodes=redis-sentinel-0:26379,redis-sentinel-1:26379,redis-sentinel-2:26379
reactor.cache.redis.sentinel.master-name=mymaster
reactor.cache.redis.sentinel.master-check-ms=1000
reactor.cache.redis.username=app-cache-user
reactor.cache.redis.password=${REDIS_PASSWORD}
```

`reactor.cache.redis.sentinel.master-check-ms`, `reactor.cache.redis.topology-refresh-ms` değerinden ayrıdır. Sentinel failover için ucuz ve sık master kontrolü gerekir. Cluster slot topology refresh daha seyrek kalabilir. Güvenli başlangıç değeri `1000` ms'dir.

Sentinel için ayrı ACL gerekiyorsa:

```properties
reactor.cache.redis.sentinel.username=sentinel-user
reactor.cache.redis.sentinel.password=${REDIS_SENTINEL_PASSWORD}
```

Cluster, Redis tarafında shard kullanıyorsanız doğru seçimdir. Library `CLUSTER SLOTS` bilgisini yükler, key'i owner node'a yönlendirir, `MOVED`/`ASK` cevabını işler ve cross-slot `MGET`/`setMany` işlerini güvenli gruplar:

```properties
reactor.cache.redis.topology=cluster
reactor.cache.redis.nodes=redis-cluster-0:6379,redis-cluster-1:6379,redis-cluster-2:6379
reactor.cache.redis.cluster.max-redirects=5
reactor.cache.redis.topology-refresh-ms=30000
reactor.cache.redis.database=0
```

Redis Cluster database selection desteklemez. `reactor.cache.redis.database` değeri `0` kalmalıdır. Çoklu key locality gerekiyorsa Redis hash tag kullanın:

```text
customer:{1001}:profile
customer:{1001}:orders
```

Aynı tag aynı slota gider.

Kubernetes notu: Cluster node'ları uygulama pod'undan erişilebilir adresleri announce etmelidir. Redis `CLUSTER SLOTS` veya `MOVED` içinde pod-local ya da container-local adres döndürürse client doğru olsa bile routing başarısız olur.

## Production Kontrol Listesi

- Ayrı CQRS uygulamalarında `read-only` ve `write-only` kullanın. Alışkanlıkla iki veri yolunu açmayın.
- Connection, max-in-flight, response byte ve işlem timeout değerlerini sınırlı tutun.
- TTL değerini ilgili projection'ın yenileme aralığından uzun tutun.
- Bağımsız zamanlanan her projection için ayrı lock adı kullanın.
- Cache erişilebilirliği zorunluysa Sentinel veya Cluster kullanın.
- Pod limitleriyle restart/failover, c64/c256 yük, p99, rejection, RSS ve yük sonrası idle testi yapın.
- Cache miss durumunu normal iş sonucu olarak ele alın. Transport hatası gibi tekrar denemeyin.
- Parolayı takip edilen property dosyasına veya release artifact'ine yazmayın.

## Sık Yenilemeleri Aynı Ana Toplamayın

Varsayılan davranışta interval, önceki iş bittikten sonra başlar. İş süreleri
farklıysa başlangıçta aralıklı çalışan projection'lar zamanla aynı ana kayabilir.
Sık ve bağımsız yenilemelerde başlangıç fazını koruyan seçeneği açabilirsiniz:

```properties
sample.writer.phase-anchored=true
sample.writer.interval-ms=500
sample.writer.detail.initial-delay-ms=2000
sample.writer.segment.initial-delay-ms=2100
sample.writer.status.initial-delay-ms=2200
sample.writer.campaign.initial-delay-ms=2300
sample.writer.meta.initial-delay-ms=2400
```

Her projection, monoton saat üzerinde kendi başlangıç aralığını korur. Uzayan
iş nedeniyle kaçan zaman dilimleri peş peşe çalıştırılmaz. Aynı projection kendi
kendiyle eşzamanlı çalışmaz. Thread sınırı, Redis kilidi, fencing, TTL ve kapanış
kuralları değişmez. Ek worker veya kuyruk açılmaz. Varsayılan değer `false` olur.
İş bittikten sonra tam bir interval dinlenmesi gerekiyorsa varsayılanı koruyun.
Tek seferlik çalışma değişmez. TTL; interval, beklenen en uzun iş/kesinti süresi
ve güvenlik payının toplamından uzun olmalıdır.

Bu kaynak kod seçeneği başlangıç zamanını düzenler. İşin çalışma süresini
kısaltmayı veya daha düşük p99'u garanti etmez. Yeni production varsayılanı değildir.

## Kısa Sözlük

| Terim | Basit anlamı |
| --- | --- |
| Projection | Bir endpoint veya sorgu biçimi için hazırlanmış okuma modeli |
| Snapshot | Tutarlı biçimde yayınlanan, sürümlü projection veri grubu |
| Fenced lock | Eski writer'ın yayın yapmasını ownership token ile engelleyen dağıtık kilit |
| Access mode | Açılan native veri yolu: okuma, yazma veya ikisi |
| Sentinel | Sentinel node'larıyla Redis primary discovery ve failover |
| Cluster | Redis slot'larının birden fazla primary node'a dağıtılması |
| In-flight | Başlamış fakat henüz tamamlanmamış işlem |
| Native handle | Body Rust belleğinde kalırken Java'nın taşıdığı küçük response kimliği |

Sürüm ayrıntıları: [java-rust-cache 0.9.3](docs/RELEASE_NOTES_v0.9.3.tr.md).
