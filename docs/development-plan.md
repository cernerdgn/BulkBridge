# BulkBridge — Son kapsam ve teslim kontrolü

Hedef: Zorunlu gereksinimleri karşılayan, test edilmiş ve teslim edilebilir bir uygulama.
Önceki çalışan validator, MessageCode ve enum'lar korundu. MSRS'den kurum kodu, bağlantı
bilgisi veya gerçek veri kopyalanmadı. Proje mevcut repository üzerinde tamamlandı.

## Zorunlu backend

- [x] CSV upload REST API, boyut/format/header kontrolü, güvenli UUID dosya saklama.
- [x] UUID job ID; streaming reader, BOM/quoted/multiline kayıt ve boyut sınırları.
- [x] CustomerValidator/MessageCode; alan uzunlukları ve PostgreSQL uyumlu tarih kontrolü.
- [x] Yapılandırılabilir 1000 kayıtlık chunk; JdbcTemplate toplu insert.
- [x] Ayrı Customer ID/National ID unique constraint, ON CONFLICT DO NOTHING, kesin RETURNING sayımı.
- [x] Başarılı/hatalı/mükerrer sayaçlar; ortak JPA/JDBC chunk transaction ve rollback.
- [x] Commit sonrası worker başlatma; atomik job claim; bounded executor ve rejection.
- [x] Aynı anda birden fazla dosya; job lifecycle ve commit edilmiş progress.
- [x] History/pagination, detail/summary, hata listesi ve streaming CSV export.
- [x] Global Exception Handler, Basic Auth, güvenli SLF4J logları, Swagger.
- [x] PostgreSQL/Flyway; Dockerfile, Compose, networking, volume ve health check.
- [x] 51 unit + 27 integration testi; gerçek HTTP/PostgreSQL doğrulaması.
- [x] Depoda 10.000 kayıt örneği; 1 milyon kayıt generator ve gerçek kapasite testi.
- [x] Süre, records/second ve JVM heap örneklemesi; DB sayaçları ve hata export'u doğrulaması.
- [x] Gerçek EXPLAIN ANALYZE; README, mimari ve API dokümantasyonu.

## Ölçüm kanıtları

- docs/measurements/functional-10000.json
- docs/measurements/capacity-1000000.json
- docs/measurements/*.explain.txt
- docs/performance-results.md

Aynı dosya tekrar yüklenince beklenen duplicate sayıları değişir. Kapasite ölçümü
tek dosya/tek ortam çalışmasıdır; tüm yükler için performans garantisi değildir.

## Frontend

- [x] Tek React + Ant Design dashboard: upload, job listesi, progress, sayaçlar ve rapor indirme.
- [x] Basic Auth giriş/çıkış; parola yalnızca bellekte, sayfa yenilendiğinde yeniden giriş.
- [x] Gerçek Chrome ile upload, 1 başarılı/1 hatalı/1 mükerrer sayaç ve CSV indirme smoke testi.
- [x] Desktop/mobile görünüm; sayfada yatay taşma yok, geniş tablo kendi içinde kaydırılır.
- [x] Frontend Docker build içinde derlenip aynı Spring Boot uygulamasından sunulur.

Routing veya ek state management kütüphanesi eklenmedi.

## Kapsam dışı

Dinamik DB mesajları, Redis, gelişmiş monitoring, GitHub Actions, partition implementasyonu,
gelişmiş retry/restart, Kafka, mikroservis, Kubernetes, Spring Batch ve benchmark karşılaştırmaları.
Partition, recovery ve monitoring yalnızca kısa gelecek iyileştirmeleri olarak dokümante edildi.
