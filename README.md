# BulkBridge

CSV dosyalarındaki müşteri kayıtlarını doğrulayan ve PostgreSQL'e arka planda aktaran uygulama. Dosyalar streaming okunur, 1.000 kayıtlık yapılandırılabilir gruplarla işlenir. React arayüzünden aktarım geçmişi, kayıt sayaçları ve hata raporları görüntülenir.

**Teknolojiler:** Java 21, Spring Boot, PostgreSQL, Flyway, JPA, JdbcTemplate, React ve Ant Design.

## Docker ile çalıştırma

Docker Desktop veya Docker Engine ve Compose gereklidir.

1. Proje kökünde `.env` yoksa oluştur:

   ```sh
   cp .env.example .env
   ```

2. `.env` içindeki `DB_PASSWORD` ve `AUTH_PASSWORD` örnek değerlerini değiştir. API parolası en az **10 karakter** olmalıdır. Mevcut `.env` dosyasının üzerine kopyalama.
3. Uygulamayı başlat:

   ```sh
   docker compose up --build -d --wait
   ```

| Ekran | Adres |
|---|---|
| Dashboard | [localhost:8080](http://localhost:8080/) |
| Swagger | [API dokümantasyonu](http://localhost:8080/swagger-ui/index.html) |
| Health | [Uygulama durumu](http://localhost:8080/actuator/health) |

Giriş bilgileri `.env` içindeki `AUTH_USER` ve `AUTH_PASSWORD` değerleridir. Swagger üzerinden istek göndermek için **Authorize** düğmesini kullan.

PostgreSQL varsayılan olarak `localhost:5433` adresindedir. Flyway tabloları otomatik oluşturur. Veriler Docker volume'larında saklanır. `docker compose stop` servisleri durdurur; `docker compose down -v` kalıcı verileri de siler.

## IntelliJ ile çalıştırma

Java 21, Node.js 20.19+ ve Docker gereklidir. `.env` dosyasını yukarıdaki gibi hazırla.

Proje kökünde:

```sh
docker compose up -d postgres
docker compose stop app
npm --prefix frontend ci
npm --prefix frontend run build
./mvnw compile
```

IntelliJ'de Maven projesini yeniden yükle. Çalışma dizini proje kökü olacak şekilde `BulkBridgeApplication.main()` metodunu Run/Debug ile başlat. Dashboard ve Swagger aynı adreslerden açılır.

React kodu değişirse frontend build ve Maven derlemesini tekrarla. Docker app ile IntelliJ backend'ini aynı anda çalıştırma. Yalnız arayüz geliştirmek için backend açıkken `npm --prefix frontend run dev` kullanılabilir.

## CSV yükleme

Arayüzden [örnek CSV dosyasını](samples/customers-10000.csv) seçip **Aktarımı başlat** düğmesine bas. İşlem tamamlanınca sonuçları incele ve **Hata raporu** düğmesiyle CSV raporunu indir.

Dosya UTF-8 olmalı; sütun başlıkları aşağıdaki sırayla bulunmalıdır:

```csv
Customer ID,First Name,Last Name,National ID,Email,Phone,Birth Date,Created Date
```

Tarih biçimi `yyyy-MM-dd`, telefon alanı isteğe bağlıdır. Varsayılan sınırlar dosya başına 250 MiB ve 1 milyon kayıttır.

Örnek dosya 10.000 sentetik kayıt içerir. Kayıtlar veritabanında yoksa sonuç **9.000 başarılı, 500 hatalı, 500 mükerrer** olur. Aynı dosya tekrar yüklendiğinde **0 başarılı, 500 hatalı, 9.500 mükerrer** beklenir.

API ile yükleme örneği; `curl` parolayı sorar. Kullanıcı adını değiştirdiysen `admin` yerine kendi kullanıcı adını yaz:

```sh
curl -u admin -H 'X-Requested-With: BulkBridge' \
  -F 'file=@samples/customers-10000.csv' \
  http://localhost:8080/api/v1/imports
```

## Test ve kod biçimi

| Komut | İşlev |
|---|---|
| `./mvnw test` | Unit testler |
| `./mvnw verify` | Unit ve PostgreSQL integration testleri; Docker gerekir |
| `./mvnw spotless:check` | Java biçim kontrolü |
| `./mvnw spotless:apply` | Java biçimini düzeltme |

Integration testleri Testcontainers ile ayrı PostgreSQL üzerinde çalışır. Format kontrolü Maven derleme sürecine dahildir.

## İşlem davranışı

Her chunk ayrı transaction'dır; hata oluşursa önceki tamamlanan chunk'lar korunur. Dosya bitene kadar toplam kayıt sayısı bilinmez; ekranda işlenen kayıt sayısı gösterilir. Hiç başarılı kayıt yoksa iş durumu `FAILED` olur. Otomatik job recovery ve retry bulunmaz.

## Teknik dokümanlar

- [API endpoint'leri ve CSV kuralları](docs/api.md)
- [Mimari ve teknik tercihler](docs/architecture.md)
- [Kapasite testi, ölçümler ve çalıştırma adımları](docs/performance-results.md)
