# Mülakat notları

## 1. Mevcut kodu koruma

CustomerValidator iş kurallarını, MessageCode sabit hata kodlarını yönetiyor.
Mevcut 17 unit test başlangıçta çalıştırıldı ve geçti. Yeni reader bu yapıları kullanıyor.
CustomerCsvRecord içeriği korunarak package bildirimiyle uyumlu customer/model
klasörüne taşındı. Ek bir interface veya soyut sınıf eklenmedi.

## 2. Streaming CSV okuma

Dosya: src/main/java/com/bulkbridge/dataimport/processing/reader/CsvReader.java.

CsvReader dosyayı UTF-8 BufferedReader ile açar. Apache Commons CSV iterator'ından
her readNext çağrısında bir kayıt alınır. EOF'ta null döner. Dosyanın tümünü belleğe
alan readAllLines/getRecords kullanılmaz. Reader her dosya için ayrı oluşturulur.
AutoCloseable sayesinde try-with-resources dosyayı ve parser'ı kapatır.
Header doğrulaması başarısızsa constructor açılan kaynağı kapatır.

Header tam olarak şu sıradadır; isimler ve büyük/küçük harfler değiştirilemez:

```csv
Customer ID,First Name,Last Name,National ID,Email,Phone,Birth Date,Created Date
```

Başlangıçtaki UTF-8 BOM kabul edilir. Tırnak içindeki virgül, çift tırnak kaçışı ve
çok satırlı alanlar desteklenir. String.split(",") bu kuralları doğru çözmediği için
kullanılmadı. CSV bağımlılığı zaten pom.xml'de vardı; bağımlılık veya sürüm değişmedi.

Reader'ın sorumluluğu CSV yapısıdır. CustomerValidator TCKN, email, zorunlu alan ve
tarih gibi iş kurallarını kontrol eder. CsvRow.isValid yalnızca kolon yapısının uygun
olduğunu söyler; müşterinin iş kurallarına uygun olduğunu söylemez.

## 3. Kayıt hatası ile dosya hatasının ayrımı

Eksik/fazla kolon ve boş kayıt için CsvRow içinde mevcut INVALID_FILE hata kodu
döner; customer null olur. İşleme döngüsü bu kaydı PARSE türü hata olarak kaydedip
sonraki kayda devam edebilecek. Hata kaydetme ve runner henüz uygulanmadı.

Kapanmamış tırnakta sonraki kayıt sınırları güvenilir değildir; okuma IOException
ile durur. I/O ve encoding hataları da dosya seviyesinde ele alınır. Parser'ın ham
mesajı müşteri verisi içerebileceğinden dışarıya sabit mesaj verilir; ham cause eklenmez.
Bu, tanı ayrıntısını azaltan bilinçli bir tercihtir; runner kişisel veri içermeyen
job ID ve hata kategorisi üzerinden loglama yapacak.

Satır numarası fiziksel dosya satırı değil, header dahil mantıksal CSV kayıt numarasıdır.
İlk veri kaydı 2'dir. Bir alan satır sonu içerirse bir sonraki kayıt yine 3 olur.
Bu sözleşme ileride hata API'si ve CSV export'unda da açıklanmalıdır.

## 4. Gerçek test sonucu

```sh
./mvnw -Dtest=ImportStatusTest,CustomerValidatorTest,CsvReaderTest test
```

11 Aralık 2026: BUILD SUCCESS; 33 test, 0 failure, 0 error, 0 skipped.
10 ImportStatus, 7 CustomerValidator, 16 CsvReader testi.

Reader senaryoları: mevcut validator ile uyumluluk; UTF-8 BOM/Türkçe karakterler;
boş, yanlış, eksik, fazla, tekrarlı ve sırası değişmiş header; yalnızca header;
tırnaklı virgül/kaçış/çok satırlı alan; bozuk kolon sonrasında devam; iş kuralını
validator'a bırakma; sonraki bozuk kayıt okunana kadar hata oluşmaması;
10.000 kaydın ardışık okunması.

Bu testler PostgreSQL gerektirmez. Context/Testcontainers ve uçtan uca import
testleri bu aşamada çalıştırılmadı. 10.000 satır okuma testi kapasite testi değildir.

## 5. Mülakatta kısa cevaplar

- **Neden streaming?** Dosya boyutuyla büyüyen bir müşteri List'i oluşturmamak için.
  Sonraki aşamada runner yalnızca yapılandırılan chunk kadar kayıt biriktirecek.
- **Neden reader ile validator ayrı?** CSV sözdizimi ile müşteri iş kuralları farklı
  sorumluluklar. İkisini bağımsız test edip aynı validator'ı kullanabiliyoruz.
- **Bellek kullanımı tamamen sınırlı mı?** Henüz değil. Tek bir çok büyük CSV alanı
  parser belleğini büyütebilir. Upload dosya limiti ve kayıt/alan koruması sonraki
  güvenlik adımında tamamlanmalı; 1 milyon kayıt kapasitesi henüz ölçülmedi.
- **Docker hazırsa veritabanı da hazır mı?** Hayır. Docker servisinin çalışması,
  PostgreSQL container'ının oluşturulduğunu veya bağlantının doğrulandığını göstermez.

## 6. Docker Compose ile PostgreSQL

Dosyalar: compose.yaml, .env.example, README.md. Yerel .env Git dışında tutulur.
Şifre rastgele üretildi ve çıktıya yazılmadı. Mevcut diğer container'lar değiştirilmedi.

Compose PostgreSQL 17 major sürümünü kullanır. Bilgisayardan localhost:5433,
aynı Compose ağı içindeki uygulamadan postgres:5432 kullanılır. Bu fark host port
eşlemesi ile container ağı arasındaki farktır. Backend henüz Compose'a eklenmedi.

Named volume bulkbridge_postgres_data verileri container yaşam döngüsünden ayırır.
Container durdurmak verileri silmez. Volume silinirse veri kaybolur.
Health check pg_isready ile sunucunun bağlantı kabul etmesini kontrol eder.
Parola doğrulamasını ayrıca TCP üzerinden psql sorgusuyla yaptık.

11 Aralık 2026 doğrulamaları:

- docker compose config --quiet: başarılı.
- git check-ignore .env: .env dışlanıyor.
- docker compose up -d --wait --wait-timeout 60 postgres: başarılı.
- docker compose ps: bulkbridge-postgres-1 healthy, 127.0.0.1:5433 -> 5432.
- Container içinden şifreli TCP sorgusu: current_database = bulkbridge_db,
  current_user = bulkbridge. public şemasındaki tablo sayısı 0.

Bu doğrulamalar backend'in bağlandığını veya Flyway'in çalıştığını göstermez.
Henüz uygulama tabloları oluşturulmadı. PostgreSQL container'ı çalışır durumda bırakıldı.
Tam uygulama Docker kurulumu ve integration testleri sonraki adımlarda doğrulanacak.

**Mülakat sorusu: Neden Compose?** Veritabanının image, bağlantı ayarları, port,
volume ve hazır olma kontrolünü tek dosyada tanımlayıp aynı komutla kurabilmek için.

## 7. Flyway şeması ve Spring Boot bağlantısı

Dosyalar: src/main/resources/db/migration/V1__create_import_tables.sql,
src/main/resources/application.properties, pom.xml,
src/test/java/com/bulkbridge/BulkBridgeApplicationIT.java ve TestcontainersConfiguration.java.

Üç uygulama tablosu oluşturuldu: customers, import_jobs, import_errors.
Job ID uygulamanın üreteceği UUID'dir. İç müşteri/hata anahtarları BIGINT identity'dir.
Müşteri numarası ve TCKN ayrı unique constraint ile korunur; bu constraint'ler
PostgreSQL'de indeks de oluşturur, aynı kolonlara tekrar indeks eklenmez.

Job sayaçları BIGINT ve negatif olamaz. processed = success + error + duplicate
kuralı CHECK constraint ile zorunlu tutulur. Toplam henüz bilinmiyorsa NULL olabilir;
bilindiğinde processed toplamı aşamaz. Bu yüzden ileride chunk güncellemesi bütün
sayaçları tek UPDATE ile değiştirmelidir.

Müşteri ve hata kayıtları foreign key ile job'a bağlıdır. Otomatik cascade delete
eklenmedi. Hata tablosunda ham müşteri kaydı/TCKN kolonu yoktur.
Alan uzunlukları şemada sınırlıdır; validator'ın eşleşen uzunluk kontrolleri henüz eklenmeli.
Müşteri tarihleri DATE, işlem zamanları TIMESTAMPTZ tutulur.

Job listesi için (created_at DESC, id DESC), hata pagination/export için
(import_job_id, id), müşteri-job ilişkisi için import_job_id indeksleri eklendi.
Bunlar beklenen erişim biçimine dayalı seçimlerdir; henüz EXPLAIN ANALYZE ölçümü yapılmadı.

Bağlantı ayarları yerel .env dosyasından açık config import ile yüklenir; ortam
değişkenleri önceliklidir. Hikari max pool varsayılan 10, DB_POOL_SIZE ile değiştirilebilir.
open-in-view kapalıdır. Şemayı Flyway yönetir; Hibernate ddl-auto=validate kullanır.
JPA entity'leri henüz bulunmadığı için entity eşleşmesi sonraki adımda doğrulanacak.

**Neden Flyway?** Veritabanı değişikliklerini kodla birlikte sürümlemek ve hangi
migration'ın uygulandığını izlemek için. flyway_schema_history Flyway'in kendi
tablosudur. Uygulanmış V1 değiştirilmez; sonraki değişiklik V2 olarak eklenir.

## 8. PostgreSQL integration testleri ve gerçek sonuç

Başlangıçtaki context testi silinmedi; BulkBridgeApplicationTests yerine
BulkBridgeApplicationIT adıyla Failsafe'e taşındı. Surefire unit testleri,
Failsafe verify aşamasında integration testlerini çalıştırır. Testcontainers image'ı
Compose ile aynı postgres:17-alpine sürüm ailesine alındı.

11 Aralık 2026: ./mvnw verify BUILD SUCCESS; 33 unit + 9 integration testi,
0 failure, 0 error, 0 skipped. Geçici gerçek PostgreSQL üzerinde doğrulananlar:

- Context açılışı, V1 migration kaydı ve üç uygulama tablosu.
- Customer ID ve National ID için bağımsız unique kontrolleri.
- ON CONFLICT DO NOTHING RETURNING ile eklenen kayıtta 1, conflict'te 0 sonuç.
- Tutarsız, negatif veya toplamı aşan sayaçların reddedilmesi.
- Var olmayan job'a hata kaydı eklenmesinin foreign key ile reddedilmesi.
- Aynı Spring transaction'ındaki JDBC müşteri, hata ve sayaç değişikliklerinin rollback'i.

Son test şema/transaction altyapısını doğrular. Henüz ChunkWriter veya JPA save ile
JDBC insert'in birlikte kullanıldığı gerçek chunk iş akışı değildir; bunlar sonraki
integration testlerinde ayrıca doğrulanacak. Concurrent duplicate testi de henüz yok.

Paketlenen JAR yerel bulkbridge_db üzerinde web sunucusu olmadan başlatıldı:

```sh
java -jar target/bulkbridge-0.0.1-SNAPSHOT.jar --spring.main.web-application-type=none
```

Uygulama açıldı, Flyway V1'i uyguladı ve normal olarak kapandı. Ardından SQL ile
customers, import_jobs, import_errors, flyway_schema_history tabloları ve V1
success=true doğrulandı. PostgreSQL container'ı çalışır durumda bırakıldı.

## 9. Job/hata entity ve repository'leri

Dosyalar: dataimport/entity/ImportJob.java, ImportError.java;
dataimport/repository/ImportJobRepository.java, ImportErrorRepository.java.
Testler: dataimport/entity/ImportJobTest.java ve com/bulkbridge/ImportPersistenceIT.java.

Entity, veritabanı tablosunun Java karşılığıdır. @Entity ve @Table tabloyu,
@Column alanları eşler. @Enumerated(STRING), enum'u sıra numarası yerine PENDING
veya VALIDATION gibi adlarıyla saklar. Instant, TIMESTAMPTZ işlem zamanlarıyla eşleşir.
Yeni ImportJob UUID üretir, PENDING başlar, sayaçları sıfırdır; totalCount NULL kalır.

Lombok yalnızca getter'ları ve JPA'nın ihtiyaç duyduğu protected boş constructor'ı
üretir. Genel setter, @Data/toString veya ilişki grafiği eklenmedi.
Sayaçlar addChunkCounts ile birlikte değişir. Negatif artış ve long taşması
reddedilir; hesaplamalar alanlara atanmadan yapılır, hata nesneyi yarım güncellemez.
Metot tek başına transaction veya concurrency kontrolü sağlamaz; writer bunu
aynı transaction'da çağırmalı, runner aynı job'a tek worker sağlamalıdır.

ImportError tüm müşteri kaydını değil jobId, mantıksal kayıt numarası, tür/kod/açıklama
tutar. Job içinde List<ImportError> yoktur. Hatalar jobId ve Pageable ile ayrı
sorgulanır. Foreign key JPA ilişki nesnesi olmadan da veritabanı tutarlılığını korur.
Hata açıklamasına yalnızca sabit mesajlar konmalı; ham müşteri verisi kullanılmamalıdır.

Repository'ler Spring Data JpaRepository arayüzleridir; implementasyonunu Spring
oluşturur. Ek generic service/base repository veya elle yazılmış DAO katmanı eklenmedi.
Job geçmişi findAll(Pageable), hata listesi findByImportJobId(UUID, Pageable) ile
okunur. Sıralamada eşit zamanlar için id kullanılır. API sayfa boyutu sınırları ve
streaming export sonraki aşamadadır; bu metotlar henüz REST endpoint değildir.

**Neden JPA ve JDBC birlikte?** Job/hata yönetimini JPA ile anlaşılır tutarken
müşterilerin toplu SQL yazımını JDBC ile kontrol edebilmek için. Aynı DataSource ve
Spring transaction manager kullanıldığında ortak commit/rollback mümkündür;
yalnızca varsaymak yerine gerçek PostgreSQL'de test ettik.

## 10. Ortak JPA/JDBC transaction testi ve son durum

ImportPersistenceIT şu beş senaryoyu doğruluyor:

1. JPA ile job kaydetme, persistence context'i temizleyip PostgreSQL'den yeniden okuma.
2. Job history pagination; sayfalar arasında kayıp/tekrarlı ID olmaması.
3. Job'a özel hata pagination; başka job'ın hatalarının sonuca karışmaması.
4. JPA hata kaydı ve sayaç güncellemesiyle JDBC müşteri insert'inin birlikte commit'i.
5. Her iki yazım flush edildikten sonra gerçek CHECK ihlalinde hepsinin rollback'i.

ImportJobTest sayım birikimini, üç negatif artış senaryosunu ve long taşmasında
nesnenin değişmeden kalmasını doğruluyor. 11 Aralık 2026 son komut:

```sh
./mvnw --no-transfer-progress verify
```

BUILD SUCCESS: 38 unit + 14 integration testi, 0 failure, 0 error, 0 skipped.
Yerel bulkbridge_db ile JAR web sunucusu olmadan tekrar açıldı; Hibernate entity
eşleşmelerini doğruladı, Flyway şemanın güncel olduğunu bildirdi ve uygulama normal kapandı.

Yerel açılışta V1 ilk satırına eklenmiş dört boşluk nedeniyle checksum farkı bulundu.
Yalnızca bu boşluklar kaldırıldı; dosya checksum'ı veritabanındaki uygulanmış değerle
birebir eşleşti. Flyway history değiştirilmedi, repair yapılmadı ve veri silinmedi.
Bu olay, uygulanmış migration'ın biçimlendirmesinin bile değiştirilmemesi gerektiğini gösterir.

Job/hata JPA altyapısı tamamlandı. Gerçek ChunkWriter, job lifecycle, worker
sahiplenme, asenkron upload ve API'ler henüz yok. Concurrency/kapasite iddiası yapılmaz.

## Sıradaki adım

Validator alan uzunluğu kontrolleri ve transactional JDBC ChunkWriter.
Her adım gerçek komut/test sonucu ile doğrulanacak.

## 11. Transactional chunk işleme ve kesin duplicate sayımı

Dosya: dataimport/processing/writer/ChunkWriter.java. Varsayılan 1000 kayıtlık chunk
aynı Spring transaction'ında işlenir. Validator'ın VARCHAR sınırlarıyla eşleşen
uzunluk kontrolleri ve PostgreSQL'in desteklemediği yıl 0000 kontrolü eklendi.

Geçerli müşteriler tek parametrik çok satırlı JDBC INSERT ile yazılır. PostgreSQL VALUES
ifadesinde tarih ve UUID parametrelerinin tipleri açıkça belirtilir. ON CONFLICT DO NOTHING
iki unique constraint için de geçerlidir. RETURNING customer_id/national_id gerçekten
insert edilenleri verir; SUCCESS_NO_INFO üzerinden tahmin yoktur. Başarı sayısı bu sonucun
boyutudur. Geri kalan geçerli kayıtlar duplicate sayılır ve ayrı hata kaydına dönüşür.
Önceden Java set'iyle eleme yapılmaz: bir kaydın customer_id'si çakışıp national_id'si boşta
kalabilir; sonraki kayıt bu national_id ile başarıyla eklenebilir. Bu senaryo test edildi.

Bir kayıtta birçok validation hatası olsa da errorCount yalnızca 1 artar. Mesajlar alan
adları ve sabit açıklamalardan oluşur; girilen değerler saklanmaz/loglanmaz. Duplicate'ler
hata raporunda yer alır fakat errorCount yerine duplicateCount'a eklenir.

JPA hata kayıtları, JPA job sayaçları ve JDBC müşteriler aynı DataSource ve transaction'a
katılır. Job write lock ile okunur. Flush/commit hata verirse chunk'ın tamamı rollback olur.
Gerçek HTTP testinde ilk 100 kayıt commit edildikten sonra ikinci chunk'ta DB trigger'ı
hata verdi: müşteriler=100, processed=100, error=0 kaldı, job FAILED oldu.

## 12. Güvenli storage, streaming sınırları ve worker başlangıcı

Dosyalar: storage/FileStorageService.java, processing/reader/CsvReader.java,
dataimport/service/ImportService.java, JobLifecycle.java, processing/runner/ImportRunner.java.

Dosya adı yalnızca metadata'dır; filesystem path olarak kullanılmaz. Slash, backslash,
kontrol karakterleri, yanlış uzantı ve fazla boyut reddedilir. Dosya UUID adıyla 64 KiB
buffer üzerinden yazılır; POSIX ortamında yalnızca sahibine okuma/yazma izni verilir.
Header gerçek içerikten okunur, istemcinin MIME bildirimi format kanıtı kabul edilmez.
Multipart ve storage limitleri birlikte uygulanır. Geçersiz upload artığı silinir.

Reader, parser'a karakterleri vermeden mantıksal kayıt boyutunu sınırlar (varsayılan 16.384).
Quoted multiline alanların tamamı bu sınıra dahildir. NUL ve bozuk UTF-8 reddedilir.
Bu koruma, tek bir çok büyük alanın streaming'e rağmen heap'i büyütmesini sınırlar.
Tüm dosya veya tüm hatalar belleğe alınmaz; her dosyanın kendi reader/iterator/chunk'ı vardır.

ImportService önce dosyayı kaydeder, TransactionTemplate içinde job'ı oluşturur.
execute döndüğünde commit tamamdır; ancak bundan sonra executor.execute çağrılır.
Worker PENDING durumunu koşullu UPDATE ile PROCESSING yapar; sonuç 0 ise tekrar çalışmaz.
Her chunk sonrası ayrı transaction commit olur. Hata durumunu JobLifecycle REQUIRES_NEW
ile kaydeder; DB tamamen erişilemiyorsa bu kayıt da başarısız olabilir ve güvenli log üretilir.

## 13. Thread pool, backpressure ve yaşam döngüsü

Dosyalar: config/ImportProperties.java ve ImportConfiguration.java.
Core=2, max=4, queue=10; ThreadPoolTaskExecutor + AbortPolicy. ThreadPoolExecutor önce
core worker'ları kullanır, sonra kuyruk dolar, ardından max worker'a çıkar. Dolulukta
HTTP isteği üzerinde import çalıştıran CallerRunsPolicy kullanılmaz. HTTP 503,
Retry-After: 10 ve FAILED job ID döner; dosya tekrar yüklenebilir.

Hikari=10; max 4 worker dışında upload metadata, polling ve rapor sorgularına bağlantı
kalır. Bağlantı bütün dosya boyunca tutulmaz. Birden fazla dosya ve dolu kuyruk gerçek
HTTP integration testleriyle doğrulandı. Müşteri unique constraint'leri yarış koşullarında
koruma sağlar. Genel deadlock/bağlantı kesintisinde otomatik retry yoktur.

Graceful shutdown 30 saniye bekler. Zorla kapanış sonrası PENDING/PROCESSING kalabilir;
queue kalıcı değildir. Bu sürüm otomatik recovery vaat etmez. Yeniden upload yeni job'dır;
önceki commit edilmiş müşteriler tekrar eklenmez.

## 14. API, güvenlik ve raporlama

Dosyalar: dataimport/controller/ImportController.java, dto/*, report/ErrorReportService.java,
config/SecurityConfiguration.java, common/exception/GlobalExceptionHandler.java.

Job history/detail/summary ve hata listesi DTO döndürür; storagePath dışarıya verilmez.
History createdAt/id, hatalar id ile deterministik sıralanır. Page size en fazla100'dür.
Export, terminal job'da keyset pagination ile 1000'er hata okur; sayfa sonunda writer flush
eder. Bütün hata kayıtlarını alan getAll/list yoktur. CSV hücrelerinde formül başlatabilecek
karakterler apostrof ile kaçırılır; ham müşteri verisi rapora eklenmez.

Basic Auth kullanıcı/parolası ortamdan alınır; BCrypt hash kullanılır. İlk HTTP testinde
Spring'in delegating encoder'ı için bcrypt prefix ihtiyacı bulundu ve düzeltildi.
HTTP session tutulmaz. Upload X-Requested-With: BulkBridge ister; CORS açılmamıştır.
Swagger Basic Auth şemasını gösterir. Hatalar sabit kod/mesajla döner; stack trace veya SQL
mesajı dışarıya verilmez. Loglarda yalnızca job ID, sayaç ve hata sınıfı bulunur.

Toplam sayıyı bulmak için dosya ikinci kez taranmaz. EOF'a kadar totalCount ve yüzde null'dır;
commit edilmiş processedCount gerçek ilerlemeyi gösterir. COMPLETED/PARTIALLY_COMPLETED/
FAILED hesabında mevcut ImportStatus davranışı korundu: hiç başarılı kayıt yoksa FAILED.

## 15. Docker ve gerçek kapasite doğrulaması

Dockerfile çok aşamalı kaynak derleme yapar, Java21 runtime root olmayan kullanıcıdır.
Compose postgres:5432 adresiyle servis ağını, localhost:5433 ile host portunu ayırır.
DB ve upload volume'ları kalıcıdır. Health check'ler ve depends_on service_healthy doğrulandı.
JVM Xms128m/Xmx512m, container limit1GiB. Runtime'da jcmd bulunması ölçümü tekrarlanabilir kılar.

scripts/generate_csv.py veriyi streaming üretir; her100 kayıtta90 geçerli,5 hatalı,5 duplicate.
Örnek ve kapasite dosyaları çakışmayan ID alanları kullanır. Gerçek kişi/veritabanı verisi yoktur.
scripts/capacity_test.py dosyayı HTTP üzerinden streaming gönderir; süreyi job zamanlarından,
heap'i gerçek JVM jcmd çıktısından alır. Gerçek collector Serial GC olarak gözlendi ve
ölçüm okuyucusu buna göre çalıştırıldı. Heap tahmini yapılmadı.

11 Aralık 2026: 10.000 kayıt=9000 başarı/500 hata/500 duplicate, 0.936sn;
1 milyon=900.000 başarı/50.000 hata/50.000 duplicate, 26.414sn, 37.858,71 kayıt/sn.
1 milyon için örneklenen maksimum heap68,95MiB (41 örnek); kesin anlık tepe veya RSS değildir.
Veritabanı kayıt sayıları ve 100.001 satırlık CSV hata raporu ayrıca doğrulandı.
Ayrıntı, ortam, yöntem ve ham JSON'lar docs/performance-results.md içindedir.

EXPLAIN ANALYZE gerçek veride çalıştırıldı. Mevcut dağılımda planner hata sorgusu için
primary key index scan seçti; composite indeksin kullanıldığını iddia etmedik. Plan ve
buffer sayıları measurements dizininde. Tek sıcak-cache örneği genel performans garantisi değildir.

Son backend doğrulaması: ./mvnw --no-transfer-progress verify; 51 unit +27 integration
=78 başarılı test, 0 failure/error/skipped. Kapsam: upload/auth, CSV, 10.000 kayıt, tekrar
upload, eşzamanlı dosyalar, iki unique anahtar, limitler, gerçek rollback, rejection,
job/error pagination, terminal export ve Swagger. Yeni testler H2 kullanmaz.

Bu aşamada zorunlu backend tamamlandı. Tek sayfalık React/Ant Design arayüzü aynı
uygulamaya ekleniyor; arayüz ayrı mikroservis değildir. Önceki bölümler adım geçmişidir;
güncel teslim durumu development-plan.md içindedir.

## 16. Tek sayfalık React/Ant Design dashboard ve son teslim kontrolü

Dosyalar: frontend/src/App.jsx, main.jsx, styles.css, frontend/vite.config.js,
frontend/scripts/smoke.mjs ve Dockerfile. Tek sayfada Basic Auth girişi, CSV seçme/yükleme,
job history, seçili job'ın progress/sayaçları ve hata CSV indirme vardır.
Routing, Redux veya ek state management kütüphanesi kullanılmadı; React hook'ları yeterli.
API DTO'ları doğrudan okunur, 2 saniyelik polling ile güncellenir. Sahte veri/yüzde yoktur.
Toplam bilinmiyorsa işlenen kayıt sayısı gösterilir; FAILED durumda işlem sürüyor denmez.

Parola yalnızca React belleğinde/Authorization ref'inde kalır, storage'a yazılmaz.
Logout veya sayfa yenileme sonrasında yeniden giriş gerekir. Eski bir polling yanıtının
logout sonrası veriyi tekrar doldurmaması için authorization değişikliği kontrol edilir.
Dosya adları React metin çıktısıdır; HTML olarak yorumlanmaz.

Docker build Node22 ile npm ci/build yapar, çıktıyı Maven aşamasında static kaynaklara
kopyalar. Son kullanıcı tek Spring Boot servisine localhost:8080 üzerinden erişir.
Yerel frontend geliştirmesi Vite proxy kullanır. Deployment'ta Vite çalıştırılmaz.

Gerçek Chrome smoke testi hem geliştirme adresinde hem son Docker localhost:8080
adresinde geçti: giriş, üç sentetik kayıt upload, 1 başarı/1 hata/1 duplicate,
CSV download içeriği, 1440px desktop ve390px mobile görünüm, logout.
Sayfa yatay taşmıyor; geniş tablo kendi içinde kaydırılıyor. Ekran görüntüleri target/ui.

Son Docker build başarılı; app ve postgres healthy. Geçici Vite geliştirme sunucusu
kapatıldı, kalıcı Compose servisleri çalışır bırakıldı. .gitignore'daki storage/ kuralı
/storage/ yapıldı; Java storage paketi artık yanlışlıkla Git dışında kalmıyor.
.env ve büyük üretilmiş dosya hâlâ dışlanıyor. Gerçek veriye/kurum repository'sine yazılmadı.

## 17. Mülakat için kısa cevaplar

- **Neden 1000 kayıt?** Başlangıç için DB round-trip sayısı ile transaction süresi ve heap
  arasında anlaşılır bir denge. Yapılandırılabilir; farklı chunk boyutlarının optimumunu ölçmedik.
- **Neden Spring Batch değil?** Bu ödevin tek CSV akışı için reader/runner/writer yeterli.
  Recovery/retry gibi Spring Batch'in güçlü olduğu ek kapsam şu an istenmiyor.
- **Neden tek uygulama?** Tek veritabanında ortak transaction, tek dağıtım ve kolay takip.
  Ayrı mikroservis iletişimi bu problem için gerekli değil.
- **Aynı müşteri iki dosyada aynı anda gelirse?** Unique constraint atomik karar verir;
  ON CONFLICT atlar, RETURNING gerçek insert'leri sayar. İlk kazanacak dosya garanti edilmez.
- **İkinci chunk başarısız olursa?** İkinci chunk'taki müşteri/hata/sayaçlar birlikte rollback;
  birinci chunk kalır, job ayrı transaction'da FAILED olur.
- **Kuyruk dolarsa?** 503/Retry-After ve FAILED job kaydı; HTTP thread'inde CSV işlenmez.
- **Dosyanın kaçta kaçı bitti?** EOF'tan önce toplam bilinmiyor; kesin işlenen kayıt sayısını
  gösteriyoruz. Tahmini yüzde üretmek veya ekstra tam dosya taraması yapmıyoruz.
- **1 milyon kayıt ölçümü neyi kanıtlar?** Belirtilen ortam ve veri dağılımında gerçekten
  tamamlandığını, sayaçların doğru olduğunu ve örneklenen heap'i. Her ortam/yük için garanti değildir.
- **Hata oranı çok yükselirse?** Hatalar hâlâ chunk'larla sınırlı bellekte tutulur; JPA identity
  insert sayısı arttığı için süre değişebilir. Ölçüm dağılımımız yüzde5 validation/yüzde5 duplicate'tir.
- **Restart/recovery var mı?** Hayır. Yarım job tespiti/yeniden başlatma gelecekteki iyileştirmedir;
  tekrar upload önceki başarılı müşterileri unique constraint sayesinde çoğaltmaz.

Son doğrulama özeti: 78 backend testi başarılı; Chrome smoke başarılı; Compose iki servis
healthy; gerçek 10.000 ve1 milyon ölçümleri ve EXPLAIN ANALYZE dokümante. Git commit/push
bu çalışmada yapılmadı; mevcut kullanıcı staging durumu korunuyor.

## 18. Spotless ile Java biçim standardı

Maven'e Spotless 2.46.1 ve Google Java Format 1.24.0 eklendi. AOSP stili
4 boşluk girinti uygular; kaynak ve testlerdeki 38 Java dosyası biçimlendirildi.
`./mvnw spotless:apply` biçimi düzeltir, `./mvnw spotless:check` yalnızca kontrol eder.
Kontrol `validate` aşamasına bağlıdır; format hataları derlemeden önce görülür.
SQL migration dosyaları formatter kapsamına alınmadı; Flyway checksum'ları korunur.
Doğrulama: `./mvnw --no-transfer-progress verify` başarılı;
51 unit + 27 PostgreSQL integration testi geçti. Log: target/spotless-verification.log.
Spotless Maven yapılandırma kaynağı:
https://github.com/diffplug/spotless/blob/maven/2.46.1/plugin-maven/README.md

## 19. IntelliJ üzerinden dashboard ile çalıştırma ve parola sınırı

Kullanıcı tercihiyle API parolasının alt sınırı 10 karakter yapıldı; hata mesajı,
README ve .env.example eşitlendi. Parolanın kendisi bu değişiklikte değiştirilmedi.
İki unit test, 9 karakterin reddini ve 10 karakterin kabul edilip hash ile
doğrulanabildiğini kontrol eder.

Maven kaynaklarına frontend/dist → static eşlemesi eklendi. `npm run build`
sonrasında Maven/IntelliJ derlemesi React çıktısını Java classpath'ine kopyalar.
Böylece BulkBridgeApplication.main() ile Run/Debug yapıldığında hem dashboard
hem API localhost:8080 üzerinden sunulur. PostgreSQL Docker'da kalır;
Docker app aynı anda çalıştırılmaz. React değişiklikleri yeniden build gerektirir.

Doğrulama: Spotless, frontend build ve Maven verify başarılı;
53 unit + 27 integration = 80 test geçti. Docker app durdurulduktan sonra
yerel spring-boot:run ile dashboard, Swagger, health ve kimlik doğrulamalı
API isteği HTTP 200 döndü. Geçici doğrulama uygulaması IntelliJ'e portu bırakmak
için durduruldu. Loglar: target/ide-verification.log ve target/ide-startup.log.

## 20. Teslim dosyalarının Git'e hazırlanması

Kaynak kod, testler, Docker yapılandırması, frontend kaynakları/lock dosyası,
dokümanlar, ölçüm sonuçları ve 10.000 satırlık sentetik örnek commit kapsamındadır.
.env, target, node_modules, frontend/dist ve üretilen 1 milyon satırlık CSV dışlanır.
.gitattributes örnek CSV'nin satır sonu dönüşümünü kapatır; böylece farklı makinelerde
checkout sonrası expected.json içindeki SHA-256 ile dosya baytları eşleşir.

## 21. Koyu frontend tasarımı ve sunum rehberi

Kullanıcı tercihiyle App.jsx, main.jsx, styles.css ve index.html güncellendi.
Ant Design darkAlgorithm ile grafit zemin ve yeşil vurgu kullanıldı. Giriş ekranı
ayrı bir görünüm, çalışma alanı sol menü, aktarım adımları, dosya yükleme,
seçili işin sonuç kartları ve geçmiş tablosu olarak düzenlendi. Menü aynı sayfadaki
bölümlere gider; routing veya yeni state kütüphanesi eklenmedi. API akışı korundu.
Seçili işin UUID'si sonuçların altında görünür; sayaçlar gerçek API yanıtından gelir.

Doğrulama: npm run build ve Maven resources:resources başarılı. IntelliJ'de çalışan
localhost:8080 üzerinde gerçek Chrome testi giriş, üç sentetik kayıt upload,
1 başarı/1 hata/1 mükerrer, rapor indirme ve çıkış akışını doğruladı. Masaüstü ve
390px mobil görünüm incelendi; giriş ve panelde sayfa yatay taşmıyor.
Java backend değiştirilmedi. Üretim bundle büyüklüğü için Vite uyarısı devam ediyor;
bu, build hatası değil. Yeni arayüz çıktısı target/classes/static içine kopyalandı.

docs/BulkBridge-Mulakat-Notlari.docx yedi sayfadır. Altıncı sayfa sınıf/metot/dosya
gösterim sırasını, yedinci sayfa App.jsx, main.jsx ve styles.css anlatımını içerir.
