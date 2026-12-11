# Gerçek performans sonuçları

11 Aralık 2026, Europe/Istanbul. Çalışan Docker Compose API üzerinden ölçüldü.

| Kayıt | Başarılı | Hatalı | Mükerrer | İşleme süresi (sn) | Kayıt/sn | Örneklenen en yüksek heap (MiB) |
|---:|---:|---:|---:|---:|---:|---:|
| 10,000 | 9,000 | 500 | 500 | 0.936 | 10,683.76 | 65.29 |
| 1,000,000 | 900,000 | 50,000 | 50,000 | 26.414 | 37,858.71 | 68.95 |

## Yöntem ve sınırlar

- macOS arm64; Docker 10 CPU ve 8.218.034.176 byte bellek bildiriyor. App limit 1 GiB; JVM Xms128m/Xmx512m.
- JVM gerçek VM.flags çıktısında Serial GC kullandı. Collector varsayılmadı; heap çıktısı buna göre okundu.
- Chunk 1000, worker core2/max4, queue10, Hikari10. Bu ölçümlerde aynı anda tek dosya işlendi; eşzamanlı dosya doğruluğu ayrı integration testidir.
- İşleme süresi job startedAt/completedAt farkıdır; upload ve polling dahil değildir. 1 milyon kayıtta upload 0.887 sn, upload/polling dahil duvar süresi 27.797 sn.
- Kayıt/sn = toplam girdi kaydı / işleme süresi. Yalnızca başarılı insert hızı değildir; validation ve duplicate işlemlerini de içerir.
- Heap jcmd GC.heap_info ile örneklendi; örnekler arasında 0,5 sn beklenir, komut süresi aralığa eklenir. 10.000 kayıtta 3, 1 milyon kayıtta 41 örnek alındı. Zorunlu GC çağrılmadı.
- Tablodaki heap değerleri örneklenen maksimumdur; gerçek anlık tepe veya RSS/container toplam belleği değildir. Kısa 10.000 kayıt çalışmasında başlangıç örneği maksimumdu.
- 1 milyon testinde başlangıç heap 62,62 MiB; örneklenen maksimum 68,95 MiB. Örneklenen committed heap 123,88 MiB; Xmx512 MiB üst sınırdır, tüketim ölçümü değildir.
- 10.000 testinin ardından aynı JVM üzerinde 1 milyon testine geçildi; JVM ısınması ve farklı veri hacimleri nedeniyle bu iki satır bir benchmark karşılaştırması değildir.
- 1 milyon kayıtta customers=900.000, validation errors=50.000, duplicates=50.000 değerleri PostgreSQL sorgularıyla doğrulandı. Streaming hata CSV’si header dahil 100.001 satırdı.
- Dosyalar streaming üretildi/yüklendi. 10.000 CSV: 960.792 byte; 1 milyon CSV: 103.972.292 byte. SHA-256 ve beklenen sayılar ham JSON dosyalarındadır.
- Sonuçlar tek çalışmanın ölçümüdür; farklı donanım, dosya içeriği, eşzamanlılık ve hata oranında aynı hız/heap garanti edilmez.

## SQL planı

ANALYZE sonrası hata export sorgusuna EXPLAIN (ANALYZE, BUFFERS) uygulandı. 1 milyon çalışma sonrasında planner import_errors_pkey ile Index Scan seçti; 100 satır döndürmek için önceki job’a ait 1000 satırı filtreledi. Execution Time 0.123 ms, Planning Time 0.308 ms, shared hit=24. Bu bir sorgunun sıcak-cache örneğidir; genel sorgu süresi garantisi değildir.

## Ham kanıtlar

- [10.000 kayıt ölçümü](measurements/functional-10000.json)
- [1 milyon kayıt ölçümü](measurements/capacity-1000000.json)
- [10.000 kayıt SQL planı](measurements/functional-10000.explain.txt)
- [1 milyon kayıt SQL planı](measurements/capacity-1000000.explain.txt)

## Testi tekrarlama

Python 3.9+ ve çalışan Docker Compose uygulaması gerekir. Proje kökünde:

```sh
python3 scripts/generate_csv.py --rows 1000000 --offset 20000000 --prefix CAPACITY-NEW --output samples/generated/capacity-new.csv
python3 scripts/capacity_test.py samples/generated/capacity-new.csv --output docs/measurements/my-capacity-run.json
```

Test gerçek API üzerinden sentetik kayıt yükler, JVM heap'ini örnekler ve sayaçları
PostgreSQL ile doğrular. Başarı beklentileri çakışmayan müşteri kayıtları içindir;
her yeni ölçümde kullanılmamış `--offset` ve `--prefix` değerleri seçin.
Büyük CSV dosyaları Git dışında tutulur. Mevcut veriyi silmek gerekmez.
