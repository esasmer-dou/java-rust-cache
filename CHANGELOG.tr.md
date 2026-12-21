# Değişiklik Kaydı

## 0.16.0 - 2026-12-17

Redis ABI 6 uyumluluğunu koruyarak sürümlü L1 key yapısını, senkron Redis havuzunu ve snapshot yazımını optimize eder.

- **Sıkıştırılmış L1 Key:** Off-heap ASCII key belleği yarıya indi; 8 bayt karşılaştırma ile L1 p90 gecikmesi -%21 düştü.
- **Havuzlu Sync Arenalar:** `rust-spring` v4.16.0 ile snapshot RPS +%5,04, RSS -4,57 MiB, senkron p99 -%21 iyileşti.
- **Bellek ve Uyum:** Deferred-read tablosu 345 KiB küçüldü; `rust-java-rest` 4.16.0 ve Dubbo 0.16.0 ile uyumlu.

## 0.15.0 - 2026-12-16

`java-rust-cache` 0.15.0, Redis ABI 6 üzerinde asenkron Redis HTTP hızını ve büyük L1 snapshot verimini artırır.

- **Kilitsiz Tamamlama:** Asenkron Redis HTTP yanıtlarında kilit çekişmesi kalktı (+%11,8 RPS, -%7,4 CPU, -%8,3 medyan).
- **Hızlı Büyük Snapshot:** Büyük L1 yanıtlarında çift heap kopyası kalktı (+%7,3 RPS, -%11,7 medyan, -0,56 MiB RSS).
- **Runtime ve Uyum:** `rust-spring` 4.15.0 (4 platform) içerir; REST 4.15.0 ve `java-rust-dubbo` 0.15.0 uyumludur.

## 0.14.2 - 2026-12-13

`java-rust-cache` 0.14.2, paketli native binary dosyalarını `rust-spring` 4.14.2 ile eşitler ve bağımlılıkları hizalar.

- **Native Runtime Eşitlemesi:** Linux, macOS ve Windows paketleri açılış Glowroot temizliği ve hızlı sayaçlarla güncellendi.
- **Ekosistem Uyumu:** REST 4.14.2, Dubbo 0.14.2, Spring Dubbo 0.13.0 ve agent 0.8.0 ile uyumlu (Redis ABI 6).

## 0.14.1 - 2026-12-13

`java-rust-cache` 0.14.1, dört platformun native binary paketlerini `rust-spring` 4.14.1 sürümüne güncelleyen bir yamadır.

- **Native Binary Güncellemesi:** Linux, macOS ve Windows paketleri küçük Glowroot exporter ve Linux bellek iadesiyle geldi.
- **Ekosistem Uyumu:** `rust-java-rest` 4.14.1, `java-rust-dubbo` 0.14.1 ve agent 0.8.0 ile uyumludur (ABI 6).

## 0.14.0 - 2026-12-13

`java-rust-cache` 0.14.0, REST 4.14.0 ile uyumlu pipelined asenkron Redis okuma hatları ve tek tahsisli future sunar.

- **Pipelined Asenkron Okuma:** Zaman aşımı sarmalayıcıları yerine tek tahsisli future, kilitsiz routing ve wait-free sürüm geldi.
- **Ölçüm Kazanımları:** Asenkron RPS +%49,8 arttı; p99 -%56,5, CPU -%33,3, tepe bellek -29,6 MiB ve JIT -%21,4 düştü.
- **Sürüm Uyumu:** `rust-java-rest` 4.14.0 ile kullanın; Linux/macOS/Windows binary paketlerinde ABI 6 korundu.

## 0.13.0 - 2026-12-12

`java-rust-cache` 0.13.0, wait-free L1 snapshot sabitleme ve kilitsiz Redis hızlı yollarıyla REST 4.13.0 uyumu sunar.

- **Wait-Free Cache:** Wait-free L1 sabitleme, hizalı sayaçlar, kilitsiz tamamlama ve toplu asenkron `GET` eklendi.
- **Ölçüm Kazanımları:** OpenJ9 21: +%20,61 RPS (3.058->3.694), -%18,32 p90, -%16,89 CPU, -13,14 MiB tepe, -%12,3 JIT.
- **Platform Uyumu:** `java-rust-cache:0.13.0` sürümünü REST 4.13.0 ile kullanın; 4 platformda Redis ABI 6 değişmedi.

## 0.12.0 - 2026-12-12

`java-rust-cache` 0.12.0, REST 4.12.0 ile hizalanır ve sıfır kopyalı asenkron aktarım odaklı native runtime sunar.

- **Platform Uyumu:** `rust-java-rest` 4.12.0 ile eşitlenerek REST JIT/JSON iyileştirmelerini ve binary çerçevelemeyi alır.
- **Yalın Native Runtime:** Yalın HTTP sıcak yolu, boşta bellek kırpma ve 8 KiB worker tamponlarıyla 4 binary güncellendi.
- **ABI Kararlılığı:** `com.reactor:java-rust-cache:0.12.0` ile REST 4.12.0 kullanın; Redis ABI 6 ve topoloji değişmedi.

## 0.11.0 - 2026-11-30

`java-rust-cache` 0.11.0, kilitsiz sürümlü L1 cache isabetleri ve sıfır tahsisli okuma yollarıyla tepe belleği düşürür.

- **Sıfır Tahsisli L1:** `VersionedJsonCacheReader` ve L1 yollarında `LongAdder` JIT yükü ile gereksiz formatlama kalktı.
- **OpenJ9 Ölçümleri:** +%14,93 ortalama RPS, -%13,57 CPU/istek, -1,01 MiB RSS ve -58,71 MiB tepe bellek sağlandı.
- **Sürüm Uyumu:** `java-rust-cache:0.11.0` sürümünü REST 4.11.0 ile kullanın; 4 platformda Redis ABI 6 korundu.

## 0.10.0 - 2026-11-29

`java-rust-cache` 0.10.0, native L1 snapshot aktarımını ve toplu Redis snapshot yazımını varsayılan olarak açar.

- **Native Snapshot Açık:** `native-snapshot-enabled` (>=64 KiB) varsayılan `true` oldu; 64 bağlantıda 0,967x p99 geçti.
- **Toplu Snapshot Yazımı:** `snapshot-batch-enabled` standalone ve Sentinel Redis üzerinde kira kontrolüyle varsayılan oldu.
- **Platform Uyumu:** `java-rust-cache:0.10.0` sürümünü REST 4.10.1 ile hizalayın; Redis JNI ABI 6 değişmemiştir.

## 0.9.3 - 2026-11-24

`java-rust-cache` 0.9.3, Redis key ön ekini snapshot sürümü başına bir kez üreterek kimlik okumalarını hızlandırır.

- **Key Ön Eki:** `VersionedJsonCacheReader.getById`, key yapısını koruyarak ön eki sürüm başına bir kez üretir.
- **Gecikme ve Bellek:** REST 4.9.0 (16 conn) testinde +%3,5 RPS, p99 47,4->46,5 ms ve tepe RSS 100,15->91,60 MiB oldu.
- **Sürüm Uyumu:** `java-rust-cache:0.9.3` sürümüne güncelleyin; REST, TTL, native binary ve Redis ABI 6 değişmedi.

## 0.9.2 - 2026-11-01

`java-rust-cache` 0.9.2, REST 4.8.2 ile hizalanır; HTTP yanıtlarında JNI tampon ve Java başlık tahsislerini azaltır.

- **Yanıt Yaşam Döngüsü:** Sınırlı boyut ipuçları JNI tampon büyümesini azaltır; değişmeyen JSON yanıtlarında map açılmaz.
- **Ölçüm Doğrulaması:** 16 ve 64 bağlantılı detay/segment testleri sıfır hatayla RPS, p99 ve RSS bellek eşiklerini geçti.
- **Sürüm Uyumu:** `java-rust-cache:0.9.2` sürümünü REST 4.8.2 ile kullanın; Redis ABI 6, TTL ve topoloji değişmedi.

## 0.9.1 - 2026-10-30

`java-rust-cache` 0.9.1, Linux ve macOS ARM64 hash uyuşmazlıklarını gidermek için native manifest dosyalarını yeniler.

- **ARM64 Paketleme Düzeltmesi:** ARM64 loader doğrulaması için yan manifest dosyaları yenilendi ve paketli JAR kontrolü eklendi.
- **Değişmeyen Binary:** Dört platformun native runtime binary dosyaları bayt düzeyinde aynıdır; derleme gerekmez.
- **Sürüm Uyumu:** REST 4.8.1 (samples 0.8.1, model 0.5.1, utility 0.5.1) ile eşleştirin; Redis ABI 6 korundu.

## 0.9.0 - 2026-10-29

`java-rust-cache` 0.9.0, Redis okumalarını ve heap kopyalarını azaltmak için isteğe bağlı L1 okuma ve sahipli JSON ekler.

- **İsteğe Bağlı L1:** Snapshot fencing, kilitler ve rol ayrımını koruyarak isteğe bağlı L1 cache ve sahipli JSON eklendi.
- **Ekosistem Uyumu:** REST 4.8.0, Dubbo 0.9.0, Spring Dubbo 0.8.0, agent 0.7.1 ve model/interfaces 0.5.0 uyumludur.
- **ABI Uyumu:** JAR içindeki native runtime ile derleyin; REST 29, Dubbo 7, Spring Dubbo 3, Redis 6, Glowroot 6 korundu.

## 0.8.1 - 2026-10-20

`java-rust-cache` 0.8.1, hızlı açılış/kapanış döngülerinde telemetri exporter temizliğini düzelten native runtime içerir.

- **Exporter Sahipliği:** İlk çalışmadan önce iptal edilen telemetri artık exporter kilidini bırakır ve sonraki açılış geçer.
- **Korunan Cache API:** Redis komutları, erişim modları, TTL, snapshot fencing, Java API ve havuz ayarları değişmedi.
- **Sürüm Uyumu:** REST 4.7.1 ile hizalayın; 4 platform native runtime ile Redis ABI 6 ve Glowroot ABI 6 korundu.

## 0.8.0 - 2026-10-19

`java-rust-cache` 0.8.0, REST 4.7.0 ile snapshot güncellik denetimi, `Utf8JsonWriter` ve yalın RESP yazımı sunar.

- **Güncellik ve Hatalar:** `CacheFreshness` ek Redis komutu olmadan yaşı denetler; problem adapter 404 ve 503 ayırır.
- **Yalın G/Ç Yolları:** `Utf8JsonWriter` ve RESP tamponlama Linux RPS/p99'u artırdı; writer RSS 91,38 MiB'ye düştü.
- **Sürüm Uyumu:** REST 4.7.0 ile eşleştirin (writer için `rust-java-jdbc:4.7.0`); 4 platformda ABI 6 değişmedi.

## 0.7.7 - 2026-10-16

`java-rust-cache` 0.7.7, REST 4.6.3 ile hizalı paketli Linux ARM64 ve macOS ARM64 desteğiyle kapsamı genişletir.

- **ARM64 Native Desteği:** Windows/Linux x64 yanına REST 4.6.3 ile aynı kaynaktan Linux ARM64 ve macOS ARM64 eklendi.
- **Korunan Sözleşmeler:** Ek reflection veya varsayılan telemetri olmadan Redis key, TTL, kilit, Cluster, Sentinel korundu.
- **Sürüm Uyumu:** Java 21 üzerinde annotation processor ve native ABI kontrolleriyle doğrulandı; Redis ABI 6.

## 0.7.6 - 2026-08-21

`java-rust-cache` 0.7.6, cache runtime'ını `rust-java-rest:4.6.0` ile hizalar ve Glowroot ABI'yi 4'e yükseltir.

- **Telemetry ABI Uyumu:** İsteğe bağlı REST entegrasyonu için `rust-java-rest:4.6.0` hedeflenir; Glowroot ABI 4 oldu.
- **Korunan Kurallar:** Açık cache API'leri, Redis topolojisi, projeksiyon, TTL ve kilitleme davranışları değişmedi.
- **ABI Uyumu:** Windows ve GLIBC 2.17 Linux binary'leri (REST 29, Dubbo 7, Redis 6, Glowroot 4) içerir.

## 0.7.5 - 2026-08-18

`java-rust-cache` 0.7.5, cache kütüphanesini ve paketli native runtime dosyalarını `rust-java-rest:4.5.5` ile hizalar.

- **Runtime Hizalaması:** İsteğe bağlı REST bağımlılığı ve Windows/Linux native binary'leri `rust-java-rest:4.5.5` ile eşitlendi.
- **ABI Uyumu:** Tüm cache API, topoloji ve ABI sözleşmeleri (REST 29, Dubbo 7, Redis 6, Glowroot 3) korundu.

## 0.7.4 - 2026-08-14

`java-rust-cache` 0.7.4, REST ve Redis'i birlikte çalıştıran uygulamalar için provenance'ı `rust-java-rest:4.5.0` ile eşitler.

- **Provenance Uyumu:** Başlangıç denetimlerinin geçmesi için REST bağımlılığı ve Windows/Linux binary'leri 4.5.0 ile eşlendi.
- **ABI Uyumu:** REST 29, Dubbo 7, Redis 6, Glowroot 3 korundu; 0.7.3 veya 4.4.x binary'leri karıştırmayın.

## 0.7.3 - 2026-08-13

`java-rust-cache` 0.7.3, tek süreçli dağıtımlar için `rust-java-rest:4.4.1` ile hizalanan bir native provenance yamasıdır.

- **Doğrulanmış Provenance:** Windows ve Linux native binary'leri REST 4.4.1 hash, ABI metadata ve revizyonlarıyla eşitlendi.
- **Sürüm Uyumu:** Standalone, Sentinel, Cluster, kilitleme ve Java API korundu; `rust-java-rest:4.4.1` ile kullanın.

## 0.7.2 - 2026-08-13

`java-rust-cache` 0.7.2, `rust-java-rest:4.4.0` ile hizalanır ve Glowroot için isteğe bağlı Redis zamanlaması ekler.

- **Mikro Telemetri:** Ana uygulama etkinleştirdiğinde native Redis zamanlama özetleri Glowroot düzlemine aktarılır.
- **ABI Uyumu:** Cache davranışı ve API değişmedi; paketli binary'ler REST 28, Dubbo 7, Redis 6 ve Glowroot 1 taşır.

## 0.7.1 - 2026-08-11

`java-rust-cache` 0.7.1, Redis JNI kütüphanesini ve paketli native binary dosyalarını `rust-java-rest:4.3.0` ile hizalar.

- **Native Hizalama:** Windows ve Linux native binary dosyaları güncel kaynak revizyonundan yeni SHA-256 kayıtlarıyla derlendi.
- **ABI Kararlılığı:** Tüm cache API, Sentinel/Cluster, kilit, TTL ve REST 26, Dubbo 7, Redis 6 ABI'leri değişmedi.

## 0.7.0 - 2026-08-10

`java-rust-cache` 0.7.0, `rust-java-rest:4.2.0` (REST ABI 26) ile hizalanır ve derleme kod üretimini runtime JAR'dan ayırır.

- **Runtime Yalıtımı:** `codegen` ayrı tutulur; salt okunur/yazılır starter paketleri kapalı aktarım katmanlarını açmaz.
- **Native Doğrulama:** Windows/Linux binary'leri REST 26, Dubbo 7, Redis 6 ABI ile yenilendi; ABI 24 dosyaları kullanmayın.

## 0.6.0 - 2026-08-03

`java-rust-cache` 0.6.0, Redis G/Ç'yi Rust'ta tutarak declarative annotation ve başlatıcılarla kurulumu sadeleştirir.

- **Declarative Reader:** `@EnableRustCache` ve `@GenerateProjectionReader` (`@ProjectionIdRead`, `@ProjectionIndexRead`) eklendi.
- **Derleme Doğrulaması:** Generic sözleşmeler, boş ön ekler ve geçersiz imzalar `codegen` JAR içinde derlemede doğrulanır.
- **Writer Yaşam Döngüsü:** `ProjectionWriterApplication.runCache` eklendi; `rust-java-rest:4.1.0` ve Redis ABI 6 ile uyumlu.

## 0.5.0 - 2026-07-17

`java-rust-cache` 0.5.0, Redis aktarımını Rust'ta tutarak şablon kodu azaltır ve reader/writer sözleşmelerini ayırır.

- **Rol Bazlı API:** Salt okunur/yazılır süreçler için `VersionedJsonCacheReader` ve `VersionedJsonCacheWriter` ayrıldı.
- **Codegen ve Yanıtlar:** Ayrı `codegen` JAR içinde kayıt üretimi ile `CacheResponses` ve `CacheResponsePolicy` eklendi.
- **API Temizliği:** Eski `RustCache.versionedJson` kısayolları kalktı; `rust-java-rest:4.0.0` ve Redis ABI 6 ile uyumlu.

## 0.4.1 - 2026-07-16

`java-rust-cache` 0.4.1, Redis cache ve Dubbo'yu aynı süreçte çalıştıran uygulamalar için native kütüphaneleri günceller.

- **Native Binary Güncellemesi:** Windows/Linux x64 dosyaları yeniden derlendi; eski Dubbo ABI 6 yayınını önleyen kontrol eklendi.
- **Sürüm Uyumu:** Cache API değişmedi; REST 3.4.1 ve Dubbo 0.4.1 ile kullanın (REST 24, Dubbo 7, Redis 6).

## 0.4.0 - 2026-07-16

`java-rust-cache` 0.4.0, kullanılmayan native Redis katmanlarını ayırmamak için `read-only` ve `write-only` modları ekler.

- **Rol Bazlı Kaynak:** `RedisAccessMode` (`reactor.cache.redis.access-mode`), kullanılmayan okuma veya yazma havuzlarını açmaz.
- **Hızlı Sınır Kontrolü:** İzinsiz işlemler JNI öncesi Java'da reddedilir; varsayılan `read-write`, REST 3.4.0 (ABI 6) uyumlu.

## 0.3.1 - 2026-07-15

`java-rust-cache` 0.3.1, iş dönüşümlerini ve sınırlı zamanlamayı açık tutarak projection writer başlangıcını sadeleştirir.

- **Doğrudan Başlatıcılar:** `ProjectionWriterApplication.run` ve `start` eklendi; `CacheProperties` `ModuleContext` ile açıldı.
- **Ayarlar ve Uyum:** Zamanlayıcı, timeout, thread adı ve tipli varsayılanlar eklendi; mevcut API ve Redis ABI 5 korundu.

## 0.3.0 - 2026-07-15

`java-rust-cache` 0.3.0, Redis protokolünü Rust'ta tutarak declarative projection runtime ve düşük kopyalı okuma sunar.

- **Projection Runtime:** `CacheProperties`, `ProjectionWriterApplication` ve `VersionedJsonProjectionMaterializer` eklendi.
- **Topoloji ve Okuma:** Native yanıt handle'ları, asenkron GET ve güçlendirilmiş Sentinel/Cluster fencing eklendi.
- **ABI Güncellemesi:** Redis native ABI 5 sürümüne geçti (paketli DLL/SO kullanın); mevcut `RustCache` ve kilitler korundu.

## 0.2.4 - 2026-07-04

`java-rust-cache` v0.2.4, v0.2.3 sürümünün ardından v0.2.x serisini ilerleten artımlı bir bakım sürümüdür.

- **Sürüm Kapsamı:** v0.2.x hattını v0.2.3 sürümünden v0.2.4 sürümüne taşır (GitHub üzerinde v0.2.3...v0.2.4 farkı).
- **ABI Uyumu:** Bu sürümde kırıcı bir API, yapılandırma veya native ABI değişikliği bulunmamaktadır.

## 0.2.3 - 2026-07-04

`java-rust-cache` v0.2.3, v0.2.2 sürümünün ardından v0.2.x serisini ilerleten artımlı bir bakım sürümüdür.

- **Sürüm Kapsamı:** v0.2.x hattını v0.2.2 sürümünden v0.2.3 sürümüne taşır (GitHub üzerinde v0.2.2...v0.2.3 farkı).
- **ABI Uyumu:** Bu sürümde kırıcı bir API, yapılandırma veya native ABI değişikliği bulunmamaktadır.

## 0.2.2 - 2026-07-04

`java-rust-cache` v0.2.2, v0.2.1 sürümünün ardından v0.2.x serisini ilerleten artımlı bir bakım sürümüdür.

- **Sürüm Kapsamı:** v0.2.x hattını v0.2.1 sürümünden v0.2.2 sürümüne taşır (GitHub üzerinde v0.2.1...v0.2.2 farkı).
- **ABI Uyumu:** Bu sürümde kırıcı bir API, yapılandırma veya native ABI değişikliği bulunmamaktadır.

## 0.2.1 - 2026-07-02

`java-rust-cache` v0.2.1, v0.2.0 sürümünün ardından v0.2.x serisini ilerleten artımlı bir bakım sürümüdür.

- **Sürüm Kapsamı:** v0.2.x hattını v0.2.0 sürümünden v0.2.1 sürümüne taşır (GitHub üzerinde v0.2.0...v0.2.1 farkı).
- **ABI Uyumu:** Bu sürümde kırıcı bir API, yapılandırma veya native ABI değişikliği bulunmamaktadır.

## 0.2.0 - 2026-07-02

`java-rust-cache` v0.2.0, ilk v0.1.0 sürümünün ardından `java-rust-cache` serisini bir üst sürüme taşır.

- **Sürüm Kapsamı:** v0.1.0 ile v0.2.0 arasındaki güncellemeleri bir araya getirir (GitHub üzerinde v0.1.0...v0.2.0).
- **ABI Uyumu:** Bu sürümde kırıcı bir API, yapılandırma veya native ABI değişikliği bulunmamaktadır.

## 0.1.0 - 2026-07-01

`java-rust-cache` 0.1.0, Jedis, Lettuce, Netty veya reflection gerektirmeyen minimalist Rust-JNI Redis cache kütüphanesidir.

- **Temel Cache API:** Rust JNI TCP G/Ç üzerinde `versionedJsonReader`, `versionedJsonWriter` ve Redis kilit yardımcısı sunar.
- **Paketli Native Yükleme:** Windows/Linux x64 binary içerir; `rust-java-rest` köprüsünü veya extract dizinini kullanır.
- **Kapsam ve Doğrulama:** Çok thread'li yük ve yeniden bağlanma testlerinden geçti; standalone Redis ve K8s DNS hedefler.
