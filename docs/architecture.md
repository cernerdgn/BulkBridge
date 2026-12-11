# BulkBridge — Kısa mimari

Tek Spring Boot uygulaması; özelliklere göre paketleme. Gereksiz service interface,
base entity veya tasarım deseni yoktur. Spring Data repository arayüzlerini framework uygular.

```mermaid
flowchart LR
    A[CSV upload] --> B[UUID dosya adıyla disk]
    B --> C[Job oluştur ve commit]
    C --> D[Bounded executor]
    D --> E[Atomik job sahiplenme]
    E --> F[Streaming CsvReader]
    F --> G[1000 kayıtlık chunk]
    G --> H[CustomerValidator]
    H --> I[JDBC müşteriler + JPA hatalar/sayaçlar]
    I --> J[Chunk commit]
    J --> F
    F --> K[Job tamamlanması]
```

## Sorumluluklar ve veri modeli

ImportController HTTP/DTO katmanıdır. FileStorageService dosyayı 64 KiB buffer ile
UUID adı altında saklar, boyut/uzantı/header doğrular. ImportService job oluşturma
transaction'ını bitirdikten sonra executor'a iş verir. JobLifecycle durumları yönetir.
ImportRunner yalnızca okuma döngüsü/chunk/job akışını, ChunkWriter transaction içindeki
doğrulama ve yazımı yönetir. Reader ve validator birbirinin sorumluluğunu üstlenmez.

import_jobs: UUID, dosya metadata'sı, durum, zamanlar ve BIGINT sayaçlar.
customers: müşteri numarası ve national_id ayrı unique constraint; job foreign key.
import_errors: job ID, mantıksal kayıt numarası, sabit hata kodu/açıklaması.
Müşteri tarihleri DATE, iş zamanları TIMESTAMPTZ. Flyway şemayı yönetir; Hibernate validate eder.
Job/hata JPA entity'leridir. Müşteri insert'i JdbcTemplate ile yapılır; customer JPA entity'si yoktur.
Job içinde bütün hataları taşıyan OneToMany koleksiyonu yoktur.

## Transaction ve eşzamanlılık

1. Job oluşturma `TransactionTemplate.execute` içinde yapılır; metot döndüğünde commit tamamdır.
2. Worker conditional UPDATE ile yalnızca PENDING job'ı PROCESSING yapar; ikinci worker claim edemez.
3. Her ChunkWriter çağrısı ayrı Spring `@Transactional` transaction'dır. Runner ayrı bean olduğu için
   self-invocation sorunu yoktur. Job satırı write lock ile okunur; sayaç güncellemeleri çakışmaz.
4. JDBC müşteriler, JPA hata kayıtları ve JPA sayaç güncellemesi aynı DataSource/JpaTransactionManager'a
   katılır. Flush/commit başarısızsa hepsi rollback olur; önceki chunk'lar korunur.
5. FAILED güncellemesi, chunk transaction'ından çıktıktan sonra REQUIRES_NEW transaction'dadır.

PostgreSQL READ COMMITTED kullanılır. `exists` ardından insert yapılmaz; iki ayrı unique
constraint eşzamanlı duplicate kararını atomik verir. Çok satırlı parametrik
`INSERT ... SELECT ... ON CONFLICT DO NOTHING RETURNING customer_id, national_id` sonucu
başarıları kesin sayar. SUCCESS_NO_INFO kullanılmaz. Aynı chunk içindeki tekrarlar ve
bir anahtarı çakışıp diğerini serbest bırakan kayıtlar da DB sonucuyla değerlendirilir.
Insert sırası anahtarlarla sıralanır; yine de genel deadlock/bağlantı hatası job'ı FAILED yapar,
gelişmiş retry yoktur. İlk hangi dosyanın kaydının kazanacağı eşzamanlı çalışmada garanti edilmez.

processed = success + error + duplicate. Bir kayıttaki çoklu validation hatası tek hatalı
kayıt sayılır. Duplicate hata raporuna yazılır fakat errorCount'a eklenmez.

## Heap, I/O ve backpressure

Dosya/parsing sonuçları tamamen belleğe alınmaz. CsvReader BufferedReader + iterator kullanır,
try-with-resources ile kapanır. Parser'a ulaşmadan mantıksal kayıt 16.384 karakterle sınırlanır;
quoted multiline alanlar bu sınıra dahildir. Runner en fazla bir chunk tutar. JPA persistence
context her chunk transaction'ı sonunda biter. Export 1000'er hata okur ve sayfa sonunda flush eder.

Executor core=2, max=4, queue=10; AbortPolicy kullanır. Java executor önce core worker'ları,
sonra kuyruğu, kuyruk dolunca max worker'ları kullanır. Reddedilen yükleme 503 ve FAILED job üretir.
Hikari max=10: dört worker dışında API/job/rapor sorgularına bağlantı kalır. Tüm dosya boyunca
DB bağlantısı tutulmaz. Bu ayarlar ölçülmüş optimum değerler değildir.

Toplamı öğrenmek için CSV tekrar taranmaz. EOF'a kadar yüzde null, işlenen sayı canlıdır.
Bu tercih disk I/O'yu azaltır. Kullanıcıya tahmini yüzde sunulmaz.

## SQL, Docker ve güvenlik

Job history indeksi (created_at DESC, id DESC); hata export/list indeksi (import_job_id, id);
customers.import_job_id indeksi vardır. Unique constraint'ler kendi indeksini oluşturur.
Gerçek EXPLAIN ANALYZE sonuçları `measurements/*.explain.txt` içindedir. Mevcut ölçümde
planner hata export'u için primary key index scan seçmiştir; composite index kullanıldı iddiası yoktur.

Dockerfile Java 21 ile kaynak kodu derler, root olmayan runtime kullanıcı kullanır.
Compose servis ağı postgres:5432, host bağlantısı localhost:5433'tür. DB ve dosyalar ayrı
named volume'larda kalır; health check hazır olmadan app başlatılmaz. JVM Xmx=512 MiB,
app container memory limit=1 GiB. Kapasite ölçümünde heap ve container memory aynı kavram değildir.

Basic Auth stateless; kullanıcı/parola environment'dan gelir. Upload özel header ister,
CORS kapalıdır. SQL parametriktir. Dosya adı storage path olarak kullanılmaz; UUID üretilir.
Raw exception/SQL değerleri loglanmaz; job ID ve hata sınıfı loglanır. CSV export formül
kaçışı uygular. Yüklenen dosyalar kişisel veri içerebilir; otomatik retention uygulanmamıştır.

## Bilinen sınırlar ve gelecek

Queue kalıcı değildir. Zorla kapanışta PENDING/PROCESSING job kalabilir; otomatik recovery yok.
DB erişilemiyorsa FAILED kaydı da yazılamaz; güvenli kategorili log üretilir. Yeniden yükleme
önceki commit'leri unique constraint ile korur ama aynı job'ı kaldığı yerden sürdürmez.
Graceful shutdown worker'ları 30 saniye bekler; sınırsız tamamlanma garantisi vermez.

Gelecekte hata tablosunun hacmi/retention gereksinimine göre partition, yarım kalan job'lar için
recovery ve gelişmiş monitoring değerlendirilebilir. Bu sürümde Redis, Kafka, Spring Batch,
mikroservis, Kubernetes, dashboard monitoring veya otomatik retry yoktur.
