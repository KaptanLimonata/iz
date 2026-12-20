# Durum cümleleri: designer önerisi

Bu tablo `node design/iz2/check/status_texts.js` ile üretilir. Sol sütun developer'ın önerisi (`android/app/src/main/assets/status_texts.json`), orta sütun Takımyıldız'ın diliyle önerilen metin (`design/iz2/status_texts.json`, aynı anahtarlar ve yer tutucular). Kural `architecture/status.md` bölüm 5'tedir ve değişmez: {pencere} gün ya da gece sayısı, {miktar} yuvarlanmış fark, {gun} öğrenme için gereken gün. Ruh hali cümleleri hiç miktar ve rakam taşımaz.

**Dil:** ikinci tekil kişi, kısa, yargısız; tıbbi yorum yok, yalnız kullanıcının kendi her zamankinden hangi yöne ayrıldığı. Cümle yalnız konuşan ölçüyü anar (lead kararı, 2026-12-18): yatakta geçen süre Durum'un ölçüsü değildir; Dinlenme'nin ölçüleri saatin uyku süresi, kalkış, yatış, uykuya dalma ve gece hareketidir.

| Anahtar | Bugünkü (developer) | Önerilen | Neden |
|---|---|---|---|
| `usual` | Her zamanki gibi. | aynı | kısa ve sakin; değişmedi |
| `learning` | Seni tanıyorum: durumu söylemek için {gun} günlük kayıt gerekiyor. | aynı | uygulama seni tanıyor; aynı bilgi, daha sıcak |
| `sleep_duration-` | Son {pencere} gecede saate göre her zamankinden {miktar} az uyudun. | aynı | uyku saatten gelir, yatakta süre değil; 'saate göre' bunu söyler |
| `sleep_duration+` | Son {pencere} gecede saate göre her zamankinden {miktar} fazla uyudun. | aynı | aynı |
| `waketime-` | Son {pencere} sabah her zamankinden {miktar} erken kalktın. | aynı | kalkış sabahın ölçüsü: 'gece' yerine 'sabah' |
| `waketime+` | Son {pencere} sabah her zamankinden {miktar} geç kalktın. | aynı | aynı |
| `bedtime-` | Son {pencere} gecede her zamankinden {miktar} erken yattın. | aynı | değişmedi |
| `bedtime+` | Son {pencere} gecede her zamankinden {miktar} geç yattın. | aynı | değişmedi |
| `sleep_latency-` | Son {pencere} gecede uykuya her zamankinden {miktar} çabuk daldın. | aynı | söz dizimi: 'uykuya … çabuk daldın' |
| `sleep_latency+` | Son {pencere} gecede uykuya dalman her zamankinden {miktar} uzun sürdü. | aynı | değişmedi |
| `night_motion-` | Son {pencere} gecede her zamankinden sakin uyudun: saatte {miktar} hareket az. | aynı | parantez yerine iki nokta; 'olay' yerine 'hareket' |
| `night_motion+` | Son {pencere} gecede her zamankinden çok kıpırdadın: saatte {miktar} hareket fazla. | aynı | aynı; 'çok hareket ettin' yerine 'kıpırdadın' (yatakta dönmek) |
| `mood_valence-` | Son {pencere} günde kendini her zamankinden kötü hissettin. | aynı | değişmedi; rakam ve miktar yok |
| `mood_valence+` | Son {pencere} günde kendini her zamankinden iyi hissettin. | aynı | değişmedi; rakam ve miktar yok |
| `mood_arousal-` | Son {pencere} günde her zamankinden durgundun. | aynı | değişmedi; rakam ve miktar yok |
| `mood_arousal+` | Son {pencere} günde her zamankinden enerjiktin. | aynı | değişmedi; rakam ve miktar yok |
| `steps-` | Son {pencere} günde her zamankinden {miktar} daha az adım attın. | aynı | 'adım az attın' yerine 'daha az adım attın' |
| `steps+` | Son {pencere} günde her zamankinden {miktar} daha çok adım attın. | aynı | aynı |
| `sport_minutes-` | Son {pencere} günde her zamankinden {miktar} daha az spor yaptın. | aynı | 'daha az' akıcılık için |
| `sport_minutes+` | Son {pencere} günde her zamankinden {miktar} daha çok spor yaptın. | aynı | aynı |
| `sleep_heart_rate-` | Son {pencere} gecede uykudaki nabzın her zamankinden dakikada {miktar} atım düşüktü. | **çıkar** | nabız İz'de yok; Durum'da uyku nabzı ölçüsü yok |
| `sleep_heart_rate+` | Son {pencere} gecede uykudaki nabzın her zamankinden dakikada {miktar} atım yüksekti. | **çıkar** | nabız İz'de yok; Durum'da uyku nabzı ölçüsü yok |
| `water-` | Son {pencere} günde her zamankinden {miktar} ml daha az su içtin. | aynı | 'daha az' akıcılık için |
| `water+` | Son {pencere} günde her zamankinden {miktar} ml daha çok su içtin. | aynı | aynı |
| `screen_time-` | Son {pencere} günde ekrana her zamankinden {miktar} daha az baktın. | aynı | 'ekrana' öne alındı: 'ekrana her zamankinden … daha az baktın' |
| `screen_time+` | Son {pencere} günde ekrana her zamankinden {miktar} daha çok baktın. | aynı | aynı |
| `notifications-` | Son {pencere} günde her zamankinden {miktar} daha az bildirim geldi. | aynı | 'bildirim az geldi' yerine 'daha az bildirim geldi' |
| `notifications+` | Son {pencere} günde her zamankinden {miktar} daha çok bildirim geldi. | aynı | aynı |
| `no_data.no_records` | Henüz kayıt yok. | aynı | 'Henüz' kaydın geleceğini söyler |
| `no_data.health_connect` | Health Connect'te bu veriyi okuma izni yok. | aynı | izin tek bir veri için de eksik olabilir: 'bu veriyi' |
| `no_data.usage_access` | Kullanım verisi erişimi verilmedi. | aynı | değişmedi |
| `no_data.notification_access` | Bildirim erişimi verilmedi. | aynı | değişmedi |
| `no_data.no_watch` | Saatten veri gelmiyor. | aynı | değişmedi |

**Örnek:** `sleep_duration-`, pencere 3, miktar "1 saat" → "Son 3 gecede saate göre her zamankinden 1 saat az uyudun."; `mood_valence-`, pencere 3 → "Son 3 günde kendini her zamankinden kötü hissettin."
