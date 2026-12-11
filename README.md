# BulkBridge

CSV müşteri dosyalarını doğrulayan, PostgreSQL'e chunk bazında aktaran ve sonuçları
asenkron takip etmeyi sağlayan Spring Boot uygulaması. Java 21, Spring Boot 4.2.0,
PostgreSQL 17, Flyway, JPA ve JdbcTemplate kullanılır.

## Çalıştırma

Gereksinimler: Docker + Docker Compose. Yerel Java geliştirmesi için Java 21 gerekir.
Proje kökünde `.env` yoksa `cp .env.example .env` çalıştırıp DB_PASSWORD ve AUTH_PASSWORD
örnek değerlerini değiştir. API parolası en az 10 karakter olmalı. Mevcut `.env` üzerine
kopyalama; `.env` Git ve Docker build context'i dışındadır.

```sh
docker compose up --build -d --wait
```

- Dashboard: http://localhost:8080
- API: http://localhost:8080/api/v1/imports
- Swagger: http://localhost:8080/swagger-ui/index.html
- Health: http://localhost:8080/actuator/health
- PostgreSQL: localhost:5433 / bulkbridge_db; kullanıcı ve parola `.env` içindedir.

Compose veritabanının healthy olmasını bekler. Flyway şemayı otomatik kurar;
Hibernate `validate` ile entity eşleşmesini denetler. Uygulanmış V1 dosyasını
biçimlendirme dahil değiştirme; şema değişikliği için V2 migration ekle.

Uygulama container içinde root olmayan kullanıcıyla çalışır. Backend, veritabanını
`postgres:5432` servis adresiyle bulur. Host portları yalnızca 127.0.0.1'e açılır.
`postgres_data` veritabanını, `import_storage` yüklenen dosyaları kalıcı tutar.
Normal durdurma `docker compose stop`; **`docker compose down -v` verileri siler**.
`.env` içindeki DB parolasını değiştirmek var olan PostgreSQL kullanıcısını otomatik güncellemez.

## Örnek aktarım

Depodaki `samples/customers-10000.csv` 10.000 sentetik kayıttır. Yeni veritabanında
beklenen sonuç: 9.000 başarılı, 500 hatalı, 500 mükerrer. Aynı dosyayı tekrar yüklemek
0 başarılı, 500 hatalı ve 9.500 mükerrer üretir. Gerçek müşteri verisi içermez.

```sh
curl -u admin -H 'X-Requested-With: BulkBridge'   -F 'file=@samples/customers-10000.csv' http://localhost:8080/api/v1/imports
```

`curl` API parolasını sorar; `AUTH_USER` değiştirildiyse kullanıcı adını ona göre kullan.
HTTP 202 yanıtındaki `id` ile durum sorgulanır:

```sh
curl -u admin http://localhost:8080/api/v1/imports/JOB_ID
curl -u admin 'http://localhost:8080/api/v1/imports?page=0&size=20'
curl -u admin http://localhost:8080/api/v1/imports/JOB_ID/summary
curl -u admin 'http://localhost:8080/api/v1/imports/JOB_ID/errors?page=0&size=20'
curl -u admin http://localhost:8080/api/v1/imports/JOB_ID/errors/export -o errors.csv
```

POST için özel header zorunludur. Basic Auth stateless çalışır; CORS açılmamıştır.
Dış ağa açılacak kurulumda HTTPS kullanılmalıdır. Parola ve müşteri değerleri loglanmaz.

## CSV sözleşmesi

UTF-8; başlangıç BOM'u kabul edilir. Header isimleri ve sırası tam olarak:

```csv
Customer ID,First Name,Last Name,National ID,Email,Phone,Birth Date,Created Date
```

Tarih biçimi `yyyy-MM-dd`, telefon opsiyoneldir. TCKN biçim/checksum, zorunlu alan,
e-posta, telefon, tarihler ve alan uzunlukları doğrulanır. Checksum kontrolü bir kimliğin
gerçek bir kişiye ait olduğunu doğrulamaz. Tırnaklı virgül/çok satırlı alan desteklenir.
Hata satır numarası header dahil mantıksal CSV kayıt numarasıdır; ilk veri kaydı 2'dir.
Eksik/fazla kolon kayıt hatasıdır; bozuk tırnak/encoding veya kayıt limiti dosya işini durdurur.

## Ayarlar

| Ayar | Varsayılan |
|---|---:|
| IMPORT_CHUNK_SIZE | 1000 (1–2000) |
| IMPORT_CORE_POOL_SIZE / IMPORT_MAX_POOL_SIZE | 2 / 4 |
| IMPORT_QUEUE_CAPACITY | 10 |
| DB_POOL_SIZE | 10 |
| Dosya üst sınırı | 250 MiB |
| Kayıt üst sınırı | 1.000.000 |
| Mantıksal CSV kayıt sınırı | 16.384 karakter |
| API sayfa boyutu | 20, en fazla 100 |
| Docker JVM heap | başlangıç 128 MiB, üst sınır 512 MiB |

Dosya/kayıt limitleri `bulkbridge.import.max-file-bytes`, `max-records`,
`max-record-chars` Spring properties ile değiştirilebilir. Multipart limitleri de
`UPLOAD_LIMIT` / `UPLOAD_REQUEST_LIMIT` üzerinden ayarlanabilir; iki katmanın sınırları
birlikte dikkate alınır. Uygulama tamamını belleğe almadan dosyayı diske yazar ve okur.

## Test ve yerel geliştirme

IntelliJ Run/Debug ile backend ve dashboard'u birlikte açmak için:

1. PostgreSQL'i başlat: `docker compose up -d postgres`.
2. 8080 portunu IntelliJ'e bırak: `docker compose stop app`.
3. Node 20.19+ ile `frontend` klasöründe `npm ci` ve `npm run build` çalıştır.
4. Proje kökünde `./mvnw compile` çalıştır. Maven, `frontend/dist` çıktısını
   `target/classes/static` altına kopyalar. IntelliJ'de Maven projesini yeniden yükle.
5. Java 21 ve çalışma dizini proje kökü olacak şekilde `BulkBridgeApplication.main()`
   üzerinden Run/Debug yap. Dashboard: http://localhost:8080/ .

React kodu değişirse `npm run build` ve Maven derlemesini yeniden çalıştır.
Java kodunu değiştirirken IntelliJ Run/Debug kullanılabilir. Yalnızca veritabanı Docker'dadır.
`.env` dosyasındaki API parolası en az 10 karakter olmalıdır; parola değişince Java
uygulamasını yeniden başlat. Docker app ve IntelliJ backend'i aynı anda başlatma.

Java kaynak ve test dosyaları Spotless ile biçimlendirilir. Google Java Format'ın
AOSP stili (4 boşluk girinti) kullanılır; formatter sürümleri `pom.xml` içinde sabittir.
Format kontrolü Maven `validate` aşamasında çalışır; `test`, `package` ve `verify`
komutları format hatasında durur. Düzeltmek için `spotless:apply` çalıştırılır.

```sh
./mvnw spotless:apply   # Java dosyalarının biçimini düzelt
./mvnw spotless:check   # Dosyaları değiştirmeden biçimi kontrol et
```

```sh
./mvnw test       # Unit testler; Docker gerekmez
./mvnw verify     # Unit + gerçek PostgreSQL Testcontainers integration testleri
./mvnw spring-boot:run
```

Yerel çalıştırmada PostgreSQL container'ı yeterlidir: `docker compose up -d postgres`.
Compose app zaten 8080'i kullanıyorsa önce `docker compose stop app` çalıştır.
Proje kökündeki `.env`, açık `spring.config.import` ayarıyla okunur; gerçek ortam
 değişkenleri önceliklidir. Testcontainers geçici veritabanı açar, yerel veriyi silmez.

Doğrulanan son backend test sonucu: **53 unit + 27 integration = 80 başarılı test**.
Gerçek HTTP upload, 10.000 kayıt, tekrar upload, eşzamanlı dosyalar, iki unique anahtar,
chunk rollback, JPA/JDBC ortak transaction, executor rejection, limitler, authentication,
job/error pagination, Swagger ve CSV export test edilmiştir.

## Dashboard

React + Ant Design ile tek sayfa: giriş, CSV upload, job listesi, canlı progress/sayaçlar
ve hata raporu indirme. Routing, Redux veya ek state management kütüphanesi yoktur.
Parola yalnızca tarayıcı belleğinde tutulur; localStorage/sessionStorage'a yazılmaz.
Sayfa yenilendiğinde yeniden giriş gerekir. Docker build arayüzü derleyip Spring Boot'un
static kaynaklarına koyar; ayrı frontend sunucusu gerekmez.

Arayüz geliştirmek için Node 20.19+ ve çalışan backend ile:

```sh
cd frontend
npm ci
npm run dev
```

Vite `/api` isteklerini localhost:8080'e yönlendirir. `npm run build` production çıktısı üretir.
Tarayıcı smoke testi `frontend/scripts/smoke.mjs` içindedir. Node20+ ve Chrome ile,
frontend klasöründen `APP_URL=http://localhost:8080 node scripts/smoke.mjs` çalıştırılır.
macOS Chrome varsayılandır; başka ortamda CHROME_PATH verilebilir. Test `.env` parolasını
okur, çıktıya yazmaz; üç sentetik kayıt yükler, sayaçları ve CSV indirmeyi doğrular.
Desktop/mobile ekran görüntüleri `target/ui` altına kaydedilir.

## Kapasite testi

```sh
python3 scripts/generate_csv.py
python3 scripts/generate_csv.py --rows 1000000 --offset 10000000 --prefix CAPACITY --output samples/generated/customers-1000000.csv
python3 scripts/capacity_test.py samples/generated/customers-1000000.csv --output docs/measurements/my-capacity-run.json
```

Python 3.9+ gerekir. Son komut çalışan Compose backend'e gerçek veri yükler,
JVM heap'ini `jcmd` ile örnekler, sayaçları PostgreSQL'den doğrular ve hata CSV'sini
streaming okur. Başarı beklentileri yeni veritabanı veya çakışmayan seed/prefix içindir;
ölçümü tekrar etmek için farklı `--offset` ve `--prefix` kullan. Üretim veritabanında çalıştırma.
Büyük CSV Git dışında tutulur; generator ve beklenen sonuç üretimi tekrarlanabilir.

Gerçek 1 milyon kayıt ölçümü: **26,414 sn**, **37.858,71 kayıt/sn**;
900.000 başarılı, 50.000 hatalı, 50.000 mükerrer. Bu tek ortam/tek dosya ölçümüdür.
[Ölçüm yöntemi, heap ve sınırlar](docs/performance-results.md).

## Durum ve bilinen sınırlar

Sayaçlar yalnızca commit edilmiş chunk'ları gösterir. Dosya ikinci kez taranmadığı
 için totalCount/progressPercent EOF'a kadar null'dır; işlenen kayıt sayısı canlı artar.
Tamamı mükerrer/geçersiz veya boş dosya mevcut iş kuralıyla FAILED olur. Başarılı kayıt
varsa hatalı/mükerrer içeren dosya PARTIALLY_COMPLETED, tamamen geçerliyse COMPLETED olur.
Sistemsel hatada önceki chunk'lar korunur, o anki chunk rollback olur.

Kuyruk dolarsa 503 + Retry-After ve FAILED job ID döner. Kuyruk bellektedir; zorla kapanışta
PENDING/PROCESSING job kalabilir. Otomatik recovery/retry yoktur. Veritabanı kesintisinde
FAILED güncellemesi de yapılamayabilir. Yeniden yükleme yeni job oluşturur; unique
constraint önceki commit'lerin tekrar eklenmesini önler. Yüklenen dosyalar saklanır;
otomatik retention yoktur. Export yalnızca terminal job'lar içindir.

- [API sözleşmesi](docs/api.md)
- [Mimari ve transaction sınırları](docs/architecture.md)
- [Türkçe mülakat notları](docs/interview-notes.md)
- [Kapsam ve teslim kontrolü](docs/development-plan.md)
