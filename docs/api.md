# REST API sözleşmesi

Base path: `/api/v1/imports`. Basic Authentication; tek yapılandırılan kullanıcı.
Parola `.env`/environment üzerinden verilir. Swagger `/swagger-ui/index.html`.
Upload multipart alanı `file`, header `X-Requested-With: BulkBridge`.

| Method / path | Sonuç |
|---|---|
| POST /api/v1/imports | 202 Accepted, Location ve job JSON |
| GET /api/v1/imports?page=0&size=20 | Yeni job önce; createdAt DESC, id DESC |
| GET /api/v1/imports/{id} | Job detay ve commit edilmiş progress |
| GET /api/v1/imports/{id}/summary | Sayaç, durum, zaman ve süre özeti |
| GET /api/v1/imports/{id}/errors?page=0&size=20 | Job'a ait validation/parse/duplicate kayıtları |
| GET /api/v1/imports/{id}/errors/export | Terminal job için UTF-8 CSV attachment |

Sayfalama cevabı: `content`, `page`, `size`, `totalElements`, `totalPages`.
Sayfa sıfırdan başlar; size 1–100. Hatalar id ASC sıralanır. Export keyset pagination
ile 1000'er kayıt okur; tüm hatalar belleğe alınmaz, COUNT sorgusu yapılmaz.

Job JSON: id, fileName, fileSize, status, totalCount, processedCount, successCount,
errorCount, duplicateCount, progressPercent, createdAt, startedAt, completedAt,
failureReason, durationSeconds. Storage path dışarıya verilmez. Süre saniyedir.
Timestamps ISO-8601 UTC'dir. totalCount/progressPercent EOF'a kadar null'dır;
processedCount her chunk commit'inde artar. Başarı/hata/duplicate sayaçları ayrı tutulur.
Hata JSON: id, rowNumber, type, code, message, createdAt.

HTTP hataları: 400 bozuk dosya/header/parametre, 401 authentication, 403 yetki,
404 bulunamayan job, 409 işlem sürerken export, 413 büyük dosya, 415 yanlış content type,
503 dolu worker kuyruğu, 500 sistemsel hata. Hata cevabı `code`, `message`, `jobId` içerir;
jobId henüz job oluşturulmamışsa null'dır. 503 cevabı Retry-After: 10 içerir.
Worker hataları sonradan job durumuna yansır; ilk 202 başarıyla tamamlanma garantisi değildir.

CSV hata raporu kolonları: Row Number, Error Type, Error Code, Error Message.
Satır numarası mantıksal CSV kayıt numarasıdır; header 1, ilk veri kaydı 2.
Ham müşteri verisi rapora yazılmaz; formül başlatabilecek hücreler apostrof ile kaçırılır.
