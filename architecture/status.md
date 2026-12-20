# Durum sekmesinin hesabı

Bu belge "Durum" sekmesinin hesabını tarif eder: hangi boyutlardan oluştuğu, her ölçünün günlük değeri, kullanıcının kendi geçmişine göre değerlendirme kuralı, boyutun ve genel durumun hâli, "neden" cümleleri, eksik veri, hesabın yeri ve köprüden okunması. Görünüm (renk, parlaklık, yerleşim) tasarım belgelerindedir (`design/iz2/`); bu belge görünüme yalnız her boyut için bir hâl, yön ve neden anahtarı verir. Kayıtların kaynağı ve şeması `tracking.md`'dedir; bu belge onlara bölüm adlarıyla bağlanır. Her karar `[kilitli]` (verilmiş karar) ya da `[öneri]` (önerilen kural) etiketi taşır.

## 1. Karar ve sınırlar

- İz'de genel bir "Durum" sekmesi vardır; durum kullanıcının sağlık verilerinden ve ruh halinden hesaplanır. [kilitli]
- Her ölçü kullanıcının **kendi geçmişine** göre değerlendirilir; nüfus normu, hedef değer ya da "sağlıklı aralık" kullanılmaz. [öneri]
- Ekranda puan, indeks ya da sapma sayısı gösterilmez; durum bir hâl olarak (aşağıda, bölüm 4) ve bir "neden" cümlesiyle gösterilir. Ruh halinden türeyen hiçbir şey sayıyla gösterilmez. [kilitli] (ruh hali için) Öteki ölçülerin neden cümlesi fiziksel bir miktar taşıyabilir (örnek: "son 3 gecede her zamankinden 1 saat az uyudun"). [öneri]
- Durum tıbbi teşhis, uyarı ya da öneri yapmaz; cümleler yalnız kullanıcının kendi geçmişinden ne kadar ve hangi yöne ayrıldığını anlatır. [öneri]

## 2. Boyutlar ve ölçüler

Dört boyut vardır: Dinlenme, Ritim, Hareket, Denge; her boyut bir ya da birkaç ölçüden oluşur. [öneri] Nabız Durum'a girmez (`tracking.md` bölüm 1, "Nabız İz'de yoktur"); tek ölçüsü uyku nabzı olan Toparlanma boyutu bu yüzden yoktur. Hobi oturumları Durum ölçüsü değildir (kitap okuma gibi). [öneri]

**Gün:** uyku ve ruh hali ölçüleri uyanık güne yazılır (`tracking.md` bölüm 8, "Uyanık gün"; günü kalkışın takvim günüdür); toplam ölçüler (adım, ekran süresi, bildirim, su, spor) yerel takvim gününe (gece yarısından gece yarısına) yazılır, çünkü sabahlanan bir uyanık gün iki takvim gününü kapsar ve toplamı ikiye katlardı. [öneri]

**Ana uyku:** süresi en az `mainSleepMinutes` olan, `flagged` olmayan, kapanmış uyku gecesi (`tracking.md` bölüm 4, ritim kuralının girdisi); bölünmüş gece tek gecedir ve uyku ölçüleri birleşik geceden hesaplanır (`tracking.md` bölüm 1 "Bölünmüş gece"; `StatusData` `SleepStats.classify`'ı kullanır). Daha kısa uyku şekerlemedir ve uyku ölçülerine girmez; ana uykusu olmayan gün (sabahlama) uyku ölçülerinde **eksik** gündür, 0 değildir. Ortalamaya yalnız ana uykular girer. [kilitli] Telafi uykusu (`tracking.md` bölüm 1, "Uyku istatistikleri") uyku süresi, yatış ve kalkış saati ölçülerine girmez; yalnız telafi uykusu olan gün bu ölçülerde eksik gündür. [kilitli] Dinlenme boyutunun uyku süresi saatin kaydından, düzeni (yatış ve kalkış saatleri) elle oturumdan gelir. [kilitli]

**Yön:** `up` değer yükseldikçe iyi; `down` değer düştükçe iyi; `both` geçmişten her iki yöne ayrılmak iyi değildir. Yön bir değer yargısıdır. [öneri]

| Boyut | Ölçü (anahtar) | Günlük değer | Birim | Kaynak (`tracking.md`) | Yön | Eksik gün |
|---|---|---|---|---|---|---|
| Dinlenme | Uyku süresi (`sleep_duration`) | O uyanık günü açan ana uykularla çakışan saat kayıtlarının uyku süresi toplamı (`tracking.md` bölüm 1, "Uyku istatistikleri": uyku süresi) [kilitli] | dakika | Saatin uyku kaydı (Health Connect) | `up` | Saat kaydı yok ("saat verisi yok"; yatakta süreyle doldurulmaz; Health Connect'in kapsam satırı bunu 0 yapmaz) ya da ana uyku telafi uykusu |
| Dinlenme | Kalkış saati (`waketime`) | O günü açan en uzun ana uykunun bitişi (elle "Kalktım"), dakika olarak gece yarısından | dakika | Uyku oturumları (yatakta süre), bölüm 2 | `both` | Ana uyku yok ya da telafi uykusu |
| Dinlenme | Yatış saati (`bedtime`) | O günü açan en uzun ana uykunun başlangıcı, öğleden sonraki dakika olarak: `(başlangıç − 12:00) mod 1440` (gece yarısı geçişi kopmasın diye) | dakika | Uyku oturumları (yatakta süre), bölüm 2 | `both` | Ana uyku yok ya da telafi uykusu |
| Dinlenme | Uykuya dalma (`sleep_latency`) | Gecenin en uzun ana uykusunun (telafi uykusu da olabilir) uykuya dalma süresi `L` | dakika | Bölüm 1, "Uykuya dalma süresi" | `down` | `L` yok (saat kaydı yok ya da çakışmıyor) |
| Dinlenme | Gece hareketi (`night_motion`) | (Gecenin en uzun ana uykusu (telafi uykusu da olabilir) içindeki `motion` satırlarının sayısı + `night_steps` satırlarının sayısı) / uyku saati | olay/saat | `passive_samples`, bölüm 5 "Gece hareketinin kayıt biçimi" | `down` | Oturumda hiç `motion_sources` satırı yok (kaynaklar dinlenmemiş); satır varsa hareket 0 geçerli değerdir |
| Ritim | Günün valansı (`mood_valence`) | O uyanık günün bütün ruh hali kayıtlarının `valence` ortalaması (ritim ölçümleri, ara ölçümler; v0.2 günlerinde sabah ve akşam kaydı) | −1…1 | `mood_entries`, bölüm 4 | `up` | Kayıt yok |
| Ritim | Günün uyarılması (`mood_arousal`) | Aynı kayıtların `arousal` ortalaması | −1…1 | `mood_entries` | `both` | Kayıt yok |
| Hareket | Adım (`steps`) | Takvim gününün adım toplamı | adım | Health Connect, bölüm 1 | `up` | O gün için Health Connect'ten hiç adım kaydı gelmemiş (saat takılı değil ya da veri yok); 0 sayılmaz, Health Connect'in kapsam satırı da onu 0 yapmaz (`tracking.md` bölüm 7, `coverage`) |
| Hareket | Spor (`sport_minutes`) | Takvim gününün spor oturumlarının süresi toplamı | dakika | Spor oturumu (elle; saatin egzersiz kayıtları okunmaz) | `up` | Spor alanının oluşturulduğu günden (`trackers.createdAt`) önceki günler eksik; o günden sonra spor oturumu olmayan gün 0'dır. |
| Denge | İçilen su (`water`) | Takvim gününün su toplamı | ml | `instant_entries`, bölüm 1 "İçilen su" | `up` | Hiç su kaydı yok (girilmemiş günle içilmemiş gün ayırt edilemez) |
| Denge | Ekran süresi (`screen_time`) | Takvim gününün toplam ekran açık süresi | dakika | `passive_samples` (`screen_on`), bölüm 5 | `down` | Kullanım verisi erişimi yok ya da günün kapsamı (`tracking.md` bölüm 7, `coverage`) en az `minCoverageHours` saati örtmüyor; düşük toplamla tabana girmez. Elle düzeltilmiş gün (`passive_overrides`, `tracking.md` bölüm 1 "Pasif verinin elle düzeltilmesi") kapsamdan bağımsız sayılır. |
| Denge | Bildirim sayısı (`notifications`) | Takvim gününün bildirim toplamı | adet | `passive_samples` (`notifications`), bölüm 5 | `down` | Bildirim erişimi yok ya da günün kapsamı (dinleyicinin bağlı kaldığı aralık) en az `minCoverageHours` saati örtmüyor. Elle düzeltilmiş gün kapsamdan bağımsız sayılır. |

- **Uyku süresi ve uykuya dalma** İz'in 13T'de henüz ölçülmemiş okumasına dayanır (saat uykusu, dilim 5); **gece hareketi** 13T'de bir gece ölçüldü (`passive-sources.md` O9). Dinlenme boyutu bunlar olmadan da elle oturumdan gelen yatış ve kalkış saatleriyle hesaplanır.
- **Durum'a girmeyenler:** yatakta süre (elle oturumun süresi) Durum ölçüsü değildir: Dinlenme'nin uyku süresi saatin kaydından, düzeni yatış ve kalkış saatlerinden gelir. Ekranın kilit açılma sayısı toplanır ama Durum ölçüsü değildir. Kalori ve kilo. İkisinin de iyi ya da kötü yönü kullanıcının kişisel hedefine bağlıdır ve İz'de hedef yoktur; kalori ayrıca tahmindir (`tracking.md` bölüm 1, "Yemek"). Ekran süresi ve bildirim dışındaki pasif örnekler (şarj, kilit açma) yardımcıdır, ölçü değildir. [öneri]

## 3. Ortak hesap kuralı

Her ölçü `m` için, değerlendirme günü `T` (son tamamlanmış gün; aşağıda) için: [öneri]

- **Tamamlanmış gün:** uyku ölçüleri için bir uyanık gün, onu açan ana uyku bittiği anda tamamlanmıştır; sabah kalkınca o gecenin değeri hemen girer. Öteki ölçüler için bugün (süren takvim günü ya da süren uyanık gün) tamamlanmamıştır ve hesaba girmez; böylece sabahki az adım ya da az ekran süresi "düşük" görünmez. `T` her ölçü için ayrı belirlenir.
- **Girdi:** ölçünün günlük değerleri `x_d` (yalnız geçerli günler; eksik gün dizide yoktur, 0 sayılmaz); yapılandırma (bölüm 8). Pasif ölçülerde günlük değer geçerli değerdir: kullanıcının ya da Claude'un elle düzeltmesi varsa düzeltilmiş değer, gizlenmiş saat uykusu hesaba girmez; kaynakta değeri olmayan gün bir düzeltmeyle geçerli gün olur (`tracking.md` bölüm 1, "Pasif verinin elle düzeltilmesi"). [öneri]
- **Şimdiki pencere `C`:** `T` dahil geriye `windowDays[m]` takvim günü (örnek: 3; spor için 7). `r = ortalama(x_d, d ∈ C)`. `C`'de `minWindowDays[m]`'den az geçerli gün varsa ölçü bu hesaba girmez (sebebi "eksik veri").
- **Taban `B`:** `C`'nin ilk gününden önceki `baselineDays` takvim günü (örnek: 28); `C` tabanın içinde değildir. `B`'de `minBaselineDays`'ten az geçerli gün varsa ölçü "öğreniyor"dur.
- **Merkez ve yayılım:** `M = medyan(x_d, d ∈ B)`; `S = max(1,4826 · medyan(|x_d − M|, d ∈ B), minSpread[m])`. Medyan ve ölçeklenmiş mutlak sapma medyanı, tek tük aşırı günlerin tabanı bozmaması içindir; `minSpread` çok düzenli bir ölçüde küçük bir farkın büyük görünmesini önler.
- **Sapma:** `z = (r − M) / S`. Yöne göre işaretli sapma: `up` → `s = z`; `down` → `s = −z`; `both` → `s = −|z|`. Sonra `s` `[−zClip, zClip]` aralığına kırpılır (örnek: 3).
- **Çıktı:** ölçü başına `(s, r, M, S, hâl)`; hâl `öğreniyor`, `eksik veri` ya da hesaplandı.
- **Yatış saati:** `M` ve `r` aynı "öğleden sonraki dakika" ekseninde hesaplandığı için gece yarısından önce ve sonra yatılan geceler aynı ölçekte kalır.
- **v0.2 ruh hali günleri** iki ölçümlüdür (sabah ve akşam); günün ortalaması bu iki kayıttan alınır ve dört ölçümlü günlerle aynı tabana girer. Sabah ve akşam kaydının ortalaması gün içi dört ölçümün ortalamasından farklı bir örneklemdir; bu fark tabanın v0.2 günleri içerdiği ilk dönemde kalır ve `baselineDays` geçince kendiliğinden tabandan çıkar.

## 4. Boyutun ve genel durumun hâli

- **Boyut:** girdi boyutun ölçülerinin sonuçları; ağırlıklar `weights[m]` (örnek: hepsi 1). Hesaplanmış ölçülerin ağırlıklı ortalaması `s_D`. Hesaplanmış ölçü yoksa: en az bir ölçü "öğreniyor" ise boyut `öğreniyor`, değilse `veri yok`. [öneri]
- **Hâl basamakları:** `s_D ≤ −t2` → `belirgin düşük`; `−t2 < s_D ≤ −t1` → `düşük`; `−t1 < s_D < t1` → `olağan`; `t1 ≤ s_D < t2` → `iyi`; `s_D ≥ t2` → `belirgin iyi`. Örnek: `t1 = 0,5`, `t2 = 1,5`. Yalnız `both` yönlü ölçülerden oluşan bir boyut iyi basamaklara çıkamaz; bu, "her zamanki gibi olmak" en iyi hâl olduğu içindir. [öneri]
- **Genel durum (tek "durum"):** hâli hesaplanmış boyutların `s_D` ortalaması (boyutlar eşit ağırlıklı), aynı basamaklarla. Hesaplanmış boyut sayısı `minDimensions`'tan azsa (örnek: 2) genel durum `öğreniyor`dur. Veri yok ya da öğreniyor olan boyut ortalamaya girmez ve ekranda kendi hâliyle görünür. [öneri]
- **Görünüme verilen:** her boyut ve genel durum için hâl (yedi değerden biri: beş basamak, `öğreniyor`, `veri yok`), yön (`yukarı`, `aşağı`, yok) ve neden anahtarı (bölüm 5). Renk ve parlaklık eşlemesi görünüm tasarımının kararıdır. [öneri]

## 5. "Neden" cümleleri

- **Konuşan ölçü:** boyutun hesaplanmış ölçüleri içinde `|s| ≥ reasonThreshold` (örnek: 1) olanlardan `|s|`'i en büyük olanı. Hiçbiri eşiği geçmiyorsa cümle "her zamanki gibi"dir. Genel durumun cümlesi, `|s_D|`'si en büyük boyutun cümlesidir. [öneri]
- **Cümleler:** metinler `android/app/src/main/assets/status_texts.json`'dadır ve onaylıdır: dosya tasarım klasöründeki `design/iz2/status_texts.json`'ın bire bir kopyasıdır [kilitli]; `StatusRulesTest` iki dosyanın eşitliğini sınar, metin tasarım dosyasında değişir ve kopyalanır: ölçü ve yön başına bir şablon (`{pencere}`, `{miktar}`), `usual`, `learning` (`{gun}`), `no_data.<sebep>`. Kod `StatusTexts` (`domain/StatusRules.kt`).
- **Cümle anahtarı:** `(ölçü, yön işareti)`, dosyada `"<ölçü><+|->"`; örnek: `sleep_duration−` → "Son {pencere} gecede saate göre her zamankinden {miktar} az uyudun."; `bedtime+` → "Son {pencere} gecede her zamankinden {miktar} geç yattın."; `steps−` → "Son {pencere} günde her zamankinden {miktar} daha az adım attın."; `mood_valence−` → "Son {pencere} günde kendini her zamankinden kötü hissettin."; `mood_arousal+` → "Son {pencere} günde her zamankinden enerjiktin." Metnin değişmesi kuralı değiştirmez.
- **Miktar:** `|r − M|`, ölçünün biriminde yuvarlanarak: süre ve saat `roundMinutes`'e (örnek: 15) yuvarlanıp sözle ("yarım saat", "1 saat 15 dakika"); adım `roundSteps`'e (örnek: 500); su `roundWaterMl`'ye (örnek: 100); bildirim `roundCount`'a (örnek: 5). Yuvarlanmış miktar 0 olursa cümle "her zamanki gibi"dir. **Ritim ölçülerinin cümlesi miktar taşımaz.** [kilitli]
- **{pencere}:** `windowDays[m]` sözle ("son 3 gece", "son 7 gün").
- **Öğreniyor:** "Durumu hesaplamak için {minBaselineDays} günlük kayıt gerekiyor." **Veri yok:** sebebi anılır; sebep anahtarları `usage_access` (kullanım verisi erişimi yok), `notification_access` (bildirim erişimi yok), `health_connect` (Health Connect izni yok), `no_records` (kayıt yok). [öneri]

## 6. Eksik veri ve izinler

- Eksik gün diziye girmez ve 0 sayılmaz; hangi günün eksik olduğu bölüm 2'deki tablonun son sütunundadır. [öneri]
- Bir ölçünün izni verilmemişse (kullanım verisi erişimi, bildirim erişimi, Health Connect okuma izinleri) ölçü `veri yok`'tur ve neden cümlesi izni adıyla anar; Durum izin istemez, izin ekranına götürmez. İzin sonradan verilirse taban sıfırdan dolar ("öğreniyor"). [öneri]
- Saat takılı olmayan geceler ve günler kendi ölçülerinde eksik gündür; boyut kalan ölçüleriyle hesaplanır.
- Bir ölçünün tabanında çok uzun bir boşluk varsa (`B`'de geçerli gün `minBaselineDays`'ten az) o ölçü yeniden öğrenir; eski taban kullanılmaz.

## 7. Hesabın yeri, saklama ve köprü

- **Yer:** `domain/` içinde saf Kotlin bir fonksiyon (`StatusRules`): girdi ölçülerin günlük dizileri, değerlendirme günü ve yapılandırma; çıktı bölüm 4'teki hâller ve ölçü sonuçları. Günlük değerleri veritabanından toplayan katman ayrıdır; kural JVM birim testleriyle sınanır. [öneri]
- **Saklama:** durum saklanmaz, her gösterimde hesaplanır. Gerekçe: kayıtlar düzeltilince (bir uykunun bitişi, silinen bir kayıt) durum kendiliğinden güncel kalır, ikinci bir veri yeri oluşmaz (uykuya dalma süresiyle aynı ilke, `tracking.md` bölüm 1). Hesap en çok `baselineDays + 7` günün 12 ölçüsüdür. Geçmiş bir günün durumu aynı fonksiyonla, değerlendirme günü o gün verilerek hesaplanır (bir geçmiş görünümü için). [öneri]
- **Köprü:** Claude durumu sayılarıyla okuyabilir (sayı yasağı ekran içindir). Telefon bağlıyken köprünün içerik sağlayıcısı durumu İz'in kendi `StatusRules`'u ile hesaplayıp verir; köprünün tam yedek dışa aktarımı (şifreli kopyanın kaynağı) dışa aktarma anında hesaplanmış bir `status` bölümü taşır, telefon bağlı değilken Claude bu bölümü yaşıyla birlikte okur. Kural C# sunucusunda yeniden yazılmaz. Araç: `get_status`; girdi, çıktının alanları ve telefon bağlı değilken dönen kopyanın anlamı `claude-bridge.md` bölüm 4'tedir. Kod: kural `domain/StatusRules.kt` (`Measures`, `StatusConfig`, `StatusRules`, `StatusTexts`), günlük diziler `data/status/StatusData.kt`, hesap ve cümle `data/status/StatusService.kt` (`status(day)`, `sentence`); İz'in ekranı ve köprü aynı `StatusService`'i kullanır. [öneri]

## 8. Yapılandırma

Sayılar `assets/tracking.json` içinde `status` bölümünde durur; kod okur ve aralığını denetler, aralık dışında varsayılanı kullanır; kararla belirlenen sayılar koda gömülmez. Aşağıdaki değerler "örnek:"tir. [öneri]

| Anahtar | Anlam | Birim | Aralık | Örnek |
|---|---|---|---|---|
| `baselineDays` | Taban uzunluğu | gün | 14-90 | 28 |
| `minBaselineDays` | Öğrenmenin bittiği geçerli gün sayısı | gün | 7-60, ≤ `baselineDays` | 14 |
| `windowDays.<ölçü>` | Şimdiki pencere | gün | 1-14 | 3; `sport_minutes` 7 |
| `minWindowDays.<ölçü>` | Pencerede gereken geçerli gün | gün | 1-`windowDays` | 2; `sport_minutes` 7 |
| `minSpread.<ölçü>` | Yayılımın alt sınırı | ölçünün birimi | > 0 | `sleep_duration` 20, `bedtime` 20, `waketime` 20, `sleep_latency` 5, `night_motion` 0,5, `mood_valence` 0,1, `mood_arousal` 0,1, `steps` 1000, `sport_minutes` 15, `water` 250, `screen_time` 20, `notifications` 10 |
| `weights.<ölçü>` | Boyut içindeki ağırlık | yok | 0-5 | hepsi 1 |
| `zClip` | Sapmanın kırpılması | yok | 1-10 | 3 |
| `t1`, `t2` | Hâl basamakları | yok | 0 < `t1` < `t2` ≤ `zClip` | 0,5; 1,5 |
| `minDimensions` | Genel durum için gereken boyut | adet | 1-4 | 2 |
| `reasonThreshold` | Neden cümlesinin eşiği | yok | 0-`zClip` | 1 |
| `minCoverageHours` | Ekran süresi ve bildirimde günün geçerli sayılması için gereken kapsam | saat | 1-24 | 20 |
| `roundMinutes`, `roundSteps`, `roundWaterMl`, `roundCount` | Miktarların yuvarlanması | ölçünün birimi | > 0 | 15, 500, 100, 5 |

`minSpread` değerleri ölçülmüş bir dağılıma dayanmaz; adı konmuş başlangıç tahminidir ve kullanıcının ilk `baselineDays` günlük verisi geldikten sonra gözden geçirilir (`passive-sources.md`'deki ölçümlerle aynı ilke).

## 9. Dilim

Durum, ölçülerin kaynakları geldikçe kendiliğinden genişler (eksik ölçü "veri yok" kalır); bu yüzden uyku ve ruh hali ritmi (dilim 1 ve 3) hazır olunca kurulabilir. Yeri `tracking.md` bölüm 9'daki dilim tablosundadır. [öneri]

- **Bitti ölçütleri:** `StatusRulesTest`: medyan ve yayılım (örnek dizilerle elle hesaplanmış değerler), `minSpread` alt sınırı, üç yön, kırpma, basamak sınırları, `C`'nin tabana girmediği, bugünün (tamamlanmamış günün) girmediği, sabahlama gecesinin uyku ölçülerinde eksik gün olduğu ve süre ortalamasını düşürmediği, şekerlemenin girmediği, `veri yok` ile `öğreniyor` ayrımı, boyutun `both`-yalnız iyi basamağa çıkmadığı, genel durumda `minDimensions`; neden cümlesi seçimi ve yuvarlama; ritim cümlelerinde rakam bulunmadığını tarayan test (cümle metninde `[0-9]` yok); `tracking.json` `status` bölümünün aralık testleri; köprüde `get_status`'un telefon bağlıyken ve bağlı değilken (dışa aktarmadaki `status` bölümü) çıktısı.
