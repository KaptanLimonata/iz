# İz 2 tasarım notu: Takımyıldız

Üç yön arasından Takımyıldız seçildi; iyileştirilmesi ve kayıtları listeleme, düzenleme, içe ve dışa aktarma gibi seçeneklerin de ihmal edilmemesi istendi. Bu klasör bütün uygulamanın Takımyıldız tasarımıdır. Sonraki kararlar da buradadır: yemek fotoğrafı şimdilik yok ve Claude kullanıcının kayıtlarını da düzeltip silebilir; iki oturum birlikte sürebilir, Duş, kataloglu yemek girişi, benim bilgilerim ve kilo; katalog yönetimi; Durum sekmesi (hâlleri `architecture/status.md`); her grafikte özel tarih aralığı; uyku ortalamasına yalnız ana uykular girer; yemek aramasında sık kullanılanlar; Ev işi. Tasarım onaylandı ve yedi görünüm sorusu cevaplandı (aşağıda, "Kullanıcının kararları"); developer bu tasarımı uygular. Karanlık tema sürer, geri kalan her şey bu tasarımdır.

## Açmak

`design/iz2/index.html` dosyasını Dosya Gezgini'nden Chrome ya da Edge ile aç ve "Önizlemeyi aç"a dokun. Sunucu ve internet gerekmez (`file://`); yazı tipleri ve sesler bu klasördedir. Claude uygulamasının içindeki tarayıcı bölmesi yerel dosyayı stilsiz gösterir, önizleme orada açılmaz. Önizleme Chromium motorunda (Chrome ve Edge'in motoru) denendi.

Telefonun solundaki panel önizlemenin kendi düğmeleridir, tasarımın parçası değildir. Her ekran düğmesi uygulamayı yerinde baştan başlatır ve o ekrana uygulamadaki dokunuşların aynısıyla gider (`constellation/inventory.js`); bir yol sürerken başka bir düğmeye basılırsa önceki yol ve onun bekleyen adımları iptal edilir. Üstteki dört düğme hikâyenin saatini yönetir: "Saat +45 dk" (oturumu başlatıp 45 dakika sonra bitirmek için), "Sabaha atla" (07:52), "Bildirim çubuğu" ve "Gece geçsin, ruh hali bildirimi" (gece 07:52'ye kadar uyunur, 09:30'da günün ilk ruh hali bildirimi gelir). Adres de bir ekrana gider: `constellation/index.html#run=<ekran kimliği>`, örnek `#run=import_preview_sleep`; böyle açılınca tarayıcı kuralı gereği sesler ilk dokunuşa kadar susar. Panel çalan sesleri ve titreşim desenlerini de yazar; bilgisayar titreyemediği için titreşim anında telefon çerçevesi kısa bir an sarsılır. Pencere 780 pikselden darsa panel gizlenir.

Önizleme saati sabit bir hikâyeyle başlar (17 Aralık 23:38) ve gerçek zamanla dakika dakika ilerler; böylece her açılış aynı görünür. Veriler örnektir (`constellation/data.js`, tohumlu; 18 Ağustos ile 17 Aralık arası dört ay): kullanıcının verisi değildir; konum kalışları uydurmadır. Bellekte tutulur: ekleme, düzenleme ve silme o oturum boyunca listeyi gerçekten değiştirir, sayfa yenilenince başa döner.

## Fikir

İz'in amacı hayatın alanlarını kaydetmek ve birbirine bağlamaktır; Takımyıldız bunu görünür yapar. Ana ekran bir gök haritasıdır: her alan sabit yerinde duran bir yıldızdır, bugün kaydı olan yıldız parlar, birbiriyle ilişkili iki alanın arasındaki çizgi ikisinin de kaydı varsa yanar. İz'in kendiliğinden topladığı alanlar (ekran süresi, adım, bildirim) göğün alt kısmında daha küçük ve soluk ikinci bir takımyıldızdır. Bütün öteki ekranlar aynı gökyüzünün kararmış hâlinin üstünde açılır; liste satırları, grafikler ve formlar da yıldız diliyle çizilir: değerler ışık noktaları, süreler ışınlar, çizgi grafikleri yıldızları birleştiren çizgilerdir.

## Dokunuş kuralı

- **Gökte dokunmak alanın sayfasını açar. Basılı tutmak (0,7 sn) alanın asıl eylemini yapar:** oturumu başlatır ya da bitirir (ışık yıldızda toplanır ve tutuşur), suya 200 ml ekler, kahveye bir fincan ekler, ruh hali girişini açar, kilo için "Tartıldım"ı açar, konum için günün yerini sorar. Pasif yıldızın asıl eylemi yoktur.
- **Geri alınamaz işler basılı tutarak onaylanır** (veri silme, geri yükleme, içe aktarmada "Değiştir"): düğme 1,4-1,6 sn'de dolar, bırakılırsa bir şey olmaz. Gökteki tutuşmayla aynı hareket olduğu için yeni bir şey öğretmez.
- Kendi alanında basılı tutmanın eylemi türe bağlıdır: Sayı bir ekler, Evet/Hayır bugünü işaretler ya da işareti kaldırır, Süre, Puan ve Seçim bugünün girişini açar.
- Tek bir kaydın silinmesi onay sayfasıyla yapılır ve birkaç saniye "geri al" ile geri alınabilir; tek dokunuşla eklenen kayıt (su, kahve) da "geri al" taşır.
- Başladığı dakika içinde biten oturum yanlış dokunuş sayılır ve kaydedilmez (`tracking.md` bölüm 2); telefon bunu sessizce söyler: yumuşak geri sesi ve "Aynı dakika içinde bitti: yanlış dokunuş sayıldı, kaydedilmedi".
- Uyku sürerken öteki alanlar sönük durur ve kayıt almaz (`architecture/tracking.md` bölüm 2); dokunulunca ret sesi, ret titreşimi ve "Uyku sürerken … kaydedilmez" fısıltısı gelir. Pasif yıldızlar açık kalır.
- Kayıtlar ve içe-dışa aktarma iki dokunuşta, kaydırmadan: alan yıldızı → sayfadaki "Kayıtlar" (ya da sağ üstteki liste simgesi); gökteki ayar simgesi → en üstteki "Veri" bölümünden "İçe aktar" ya da "Dışa aktar".

## Ekranlar

Bu tablo `constellation/inventory.js`'ten `node design/iz2/check/screens_table.js` ile üretilir; her satırın ekran görüntüsü `shots/<kimlik>.png` olarak üretilir; görüntüler bu dışa aktarımda yoktur. Görüntüleri ve denetimleri `python design/iz2/check/verify.py` üretir: her ekrana çevrimdışı `file://` sayfada gerçek fare dokunuşuyla gider; kayıt yapan yollarda verinin gerçekten değiştiğini ("expect"), panel düğmeleriyle de aynı ekrana varıldığını, üst üste basılan iki panel düğmesinde yalnız ikincinin kaldığını, her ekrandan geri düğmeleriyle göğe dönüldüğünü, bütün veri silinince alan sayfalarının açıldığını, yıldızların bağ çizgilerinden uzak durduğunu denetler. Yaklaşık 40 dakika sürer, `shots/`'u yeniden yazar ve sonuçları `local/designer/verify011.json`'a koyar. Gerçek Chrome'daki ses denemesi `python design/iz2/check/audio_headed.py` (başlıklı bir Chrome penceresi beş kez açılıp kapanır). "İş 3" sütunu İş 3'ünde sayılan ekranlardan hangisini karşıladığını söyler.

<!-- ekranlar: başı -->
| Grup | Ekran | Kimlik | İş 3 |
|---|---|---|---|
| Gök | Ana gök | `home` | ana gök; alanlar arası bağların gösterimi; Nabız yok, Hobiler üst bantta |
| Gök | Uyku sürüyor | `session_running` | oturum başlatma |
| Gök | Kitap oturumu bitti | `end_reading` | oturum bitirme (kitap) |
| Yemek | Yemek bitti, ne yendi | `end_meal` | yemek girişi (oturum bitince) |
| Gök | Yanlış dokunuş | `mis_tap` | oturum modeli (aynı dakika) |
| Gök | İki oturum birlikte | `two_sessions` | eş zamanlı iki oturum |
| Gök | Hobiler sürüyor | `hobby_running` | hobi oturumu başlatma; nabızsız gök |
| Gök | Hobiler kartı | `hobby_card` | bildirim kartı (hobi) |
| Gök | İki kart | `two_cards` | eş zamanlı iki kart |
| Gök | Uyku sürerken başka alan | `locked` | oturum modeli (dışlayıcılık) |
| Gök | Bildirim kartı | `card` | bildirim kartı |
| Gök | Karttan Kalktım, şafak | `woke` | oturum bitirme |
| Gök | Ruh hali bildirimi | `rhythm_notification` | ruh hali ritmi (bildirim) |
| Gök | Ruh hali girişi | `mood_entry` | ruh hali girişi |
| Gök | Ruh hali kaydedildi | `mood_saved` | ruh hali ve günün ritmi |
| Alanlar | Uyku | `field_sleep` | uyku: yatakta (elle) ve uyku (saat) ayrı, telafi uykusu ve şekerleme ayrı; saat verileri: evreler, uykuya dalma süresi |
| Alanlar | Ruh hali ve günün ritmi | `field_mood` | ruh hali ve günün ritmi |
| Alanlar | Su | `field_water` | su |
| Alanlar | Yemek | `field_meal` | yemek (kalemler ve kalori) |
| Alanlar | Kitap | `field_reading` | kitap |
| Alanlar | Spor | `field_sport` | spor |
| Alanlar | Çalışma | `field_work` | çalışma |
| Alanlar | Duş | `field_shower` | duş |
| Alanlar | Hobiler | `field_hobby` | hobiler: tek oturum alanı, içinde tür yok |
| Alanlar | Hobiler sürüyor | `field_hobby_running` | hobi oturumu sürerken sayfası |
| Alanlar | Ev işi | `field_chores` | ev işi |
| Alanlar | Kilo | `field_weight` | kilo |
| Alanlar | Tartıldım | `add_weight` | kilo ölçümü girişi |
| Alanlar | Kilo kaydedildi | `weight_saved` | kilo ölçümü (kaydetme) |
| Alanlar | Durum | `status` | Durum sekmesi; dört boyut, Toparlanma yok |
| Alanlar | Aralık seç | `range_sheet` | özel tarih aralığı |
| Alanlar | Seçilen aralık | `range_custom` | özel tarih aralığı (seçip gösterme) |
| Alanlar | Uyku, bütün geçmiş | `range_all` | özel tarih aralığı (hazır kısayol); uyku ortalaması ana uykularla |
| Alanlar | Konum: il ve ilçe | `field_location` | konum (il, ilçe ve kalınan süre; harita yok) |
| Alanlar | Kendi alanın (Kahve) | `field_coffee` | kullanıcının tanımladığı alan |
| Alanlar | Adım | `field_steps` | adım |
| Alanlar | Ekran süresi | `field_screen` | ekran süresi |
| Alanlar | Bildirim sayısı | `field_notif` | bildirim sayısı |
| Kayıtlar | Uyku kayıtları | `records_sleep` | kayıtları listeleme (yatakta ve uyku ayrı, telafi uykusu, şekerleme, yarım oturum, Claude işareti, içe aktarılan) |
| Kayıtlar | Süzgeç: Claude | `records_claude` | Claude'un eklediği kaydın görünüşü |
| Kayıtlar | Claude'un düzelttiği kayıt | `edit_claude` | kayıt düzenleme; Claude'un düzelttiği kaydın izi |
| Kayıtlar | Düzenleme kaydedildi | `edit_saved` | kayıt düzenleme (kaydetme) |
| Kayıtlar | Elle eklenen su kaydedildi | `add_saved` | elle ekleme (kaydetme) |
| Kayıtlar | Zaman çarkı | `edit_wheel` | kayıt düzenleme (zaman) |
| Kayıtlar | Elle ekle, çakışma uyarısı | `add_overlap` | elle ekleme (çakışma uyarısıyla) |
| Kayıtlar | Silme onayı | `delete_confirm` | kayıt silme |
| Kayıtlar | Silindi, geri al | `deleted_undo` | kayıt silme (geri alma) |
| Yemek | Yemek kaydı, kalemleriyle | `edit_meal` | yemek girişi (kataloglu, düzenleme) |
| Yemek | Yemek ekle | `meal_new` | yemek girişi (elle, sonradan) |
| Yemek | Katalogdan seç | `food_pick` | yemek girişi: kategoriler, yemek seçimi |
| Yemek | Birim ve miktar | `food_item` | yemek girişi: birim, miktar, ≈ g ≈ kcal önizlemesi |
| Yemek | Kalem eklendi | `food_added` | yemek girişi |
| Yemek | Yemek kaydedildi | `meal_saved` | yemek girişi (kaydetme) |
| Yemek | Arama: eşanlam | `food_search` | yemek arama (eşanlam) |
| Yemek | Arama: Türkçe harfsiz | `food_search_fold` | yemek arama (ı/i, ş/s duyarsız) |
| Yemek | Katalogda yok | `off_catalog` | yemek girişi: katalogda olmayan yemek |
| Yemek | Yemek kataloğu | `catalog` | katalog yönetimi |
| Yemek | Düzenlenmiş hazır yemek | `catalog_edited` | katalog yönetimi: düzenlenmiş işareti, varsayılana dönme |
| Yemek | Katalog düzenlemesi kaydedildi | `catalog_saved` | katalog yönetimi (kaydetme) |
| Yemek | Varsayılana döndü | `catalog_reset` | katalog yönetimi (varsayılana dönme) |
| Yemek | Kataloğa yemek ekle | `catalog_new` | katalog yönetimi: elle yemek ekleme |
| Kayıtlar | Ruh hali kaydı | `edit_mood` | ruh hali kaydı düzenleme (renkle) |
| Kayıtlar | Su ekle | `add_water` | elle ekleme (su) |
| Kayıtlar | Kalınan yer ekle | `add_place` | elle ekleme (konum: il, ilçe, süre) |
| Kayıtlar | Adım, günlere göre | `records_passive` | kayıt listeleme (kendiliğinden toplanan) |
| Kayıtlar | Adımı düzelt | `passive_edit` | kendiliğinden toplanan veriyi düzeltme |
| Kayıtlar | Düzeltilmiş gün | `passive_edited` | kendiliğinden toplanan veri: düzeltilmiş işareti |
| Kayıtlar | Kaynağın değerine dön | `passive_revert` | kendiliğinden toplanan veri: kaynağa dönme |
| Bağlar | Sabah rengi ve gece | `link_morning_sleep` | alanlar arası bağlar |
| Bağlar | Uyku ve günün ritmi | `link_day_rhythm` | alanlar arası bağlar |
| Bağlar | Uyku ve günün ritmi, uykuya göre | `link_day_rhythm_sorted` | alanlar arası bağlar (sıralama) |
| Bağlar | Son ekran ve uykuya geçiş | `link_screen_sleep` | alanlar arası bağlar |
| Bağlar | Adım ve yerler | `link_steps_places` | alanlar arası bağlar |
| Veri | İçe aktar | `import` | içe aktarma |
| Veri | Dosya seçici (sistem) | `file_picker` | içe aktarma (uyku metni) |
| Veri | Uyku metni önizlemesi | `import_preview_sleep` | içe aktarma (uyku metni) |
| Veri | İçe aktarıldı | `import_done` | içe aktarma |
| Veri | Zaman Çizelgesi önizlemesi | `import_timeline` | içe aktarma (Google Zaman Çizelgesi) |
| Veri | Yedekten geri yükleme | `restore_confirm` | içe aktarma (yedek geri yükleme) |
| Veri | Geri yüklendi | `restore_done` | içe aktarma (yedek geri yükleme) |
| Veri | Dışa aktar | `export` | dışa aktarma (CSV, tam yedek) |
| Veri | Paylaş (sistem) | `share_sheet` | dışa aktarma (tam yedek) |
| Veri | Bir alanın CSV'si | `export_csv` | dışa aktarma (CSV) |
| Veri | Verileri sil | `data_delete` | ayarlar (veri silme) |
| Ayarlar | Ayarlar | `settings` | ayarlar (ses düzeyi, titreşim, hatırlatmalar) |
| Ayarlar | İzinler | `permissions` | ayarlar (izinler) |
| Ayarlar | Fiziksel aktivite, açıklama | `perm_activity` | izin isteği akışı (fiziksel aktivite) |
| Ayarlar | Fiziksel aktivite (sistem) | `perm_activity_system` | izin isteği akışı (fiziksel aktivite) |
| Ayarlar | Kullanım verisi (sistem) | `perm_usage_system` | izin isteği akışı (kullanım verisi) |
| Ayarlar | Bildirim erişimi (sistem) | `perm_notif_system` | izin isteği akışı (bildirim erişimi) |
| Ayarlar | Health Connect (sistem) | `perm_hc_system` | izin isteği akışı (Health Connect) |
| Ayarlar | İzin verildi | `perm_granted` | izin isteği akışı |
| Ayarlar | İlk Yattım'da izin sorusu | `perm_first_sleep` | izin isteği akışı (fiziksel aktivite) |
| Ayarlar | İzin reddedildi | `perm_denied` | izin isteği akışı (reddedilme) |
| Ayarlar | Benim bilgilerim | `profile` | ayarlarda benim bilgilerim |
| Ayarlar | Alanlar | `fields` | alanlar (yeni, arşiv) |
| Ayarlar | Yeni alan | `new_field` | yeni alan; gökte yer bulma kuralı |
| Ayarlar | Yeni yıldız doğdu | `new_field_born` | gökte yer bulma kuralı |
| Ayarlar | Puan türünde alan | `field_rating` | kullanıcının tanımladığı alan (Puan) |
| Ayarlar | Seçim türünde alan | `field_choice` | kullanıcının tanımladığı alan (Seçim) |
| Ayarlar | Claude köprüsü | `bridge` | Claude'un eklediği kaydın görünüşü |
| Ayarlar | Ayarlar, bilgisayarla son eşitleme | `settings_sync` | bilgisayarla son eşitleme satırı |
| Ayarlar | Ayarlar, eşitleme gecikti | `settings_sync_stale` | bilgisayarla son eşitleme satırı |
| Ayarlar | Ayarlar, eşleşmemiş | `settings_sync_unpaired` | bilgisayarla son eşitleme satırı |
| Ayarlar | Eşitlendi | `sync_ok` | eşitleme durumu: eşitlendi |
| Ayarlar | Eşleşmemiş, eşleştirme adımları | `sync_unpaired` | eşitleme durumu: eşleşmemiş; eşleştirme (claude-bridge.md bölüm 7) |
| Ayarlar | Eşleşti, deneme turu tamam | `sync_paired_now` | eşleştirme anı (pair yolu) |
| Ayarlar | Eşleşti, deneme turu ulaşamadı | `sync_pair_fail` | eşleştirme anı (deneme turu başarısız) |
| Ayarlar | Eşleşti, ilk tur bekleniyor | `sync_never` | eşitleme durumu: eşleşmiş, hiç eşitlenmemiş |
| Ayarlar | Eşleşti, denemeler ulaşamadı | `sync_never_fail` | eşitleme durumu: hiç eşitlenmemiş, denemeler başarısız |
| Ayarlar | Son deneme ulaşamadı | `sync_ok_fail` | eşitleme durumu: Tailscale'e ya da bilgisayara ulaşılamıyor |
| Ayarlar | Uzun süredir eşitlenmedi | `sync_stale` | eşitleme durumu: uzun süredir eşitlenmedi (bildirim yok) |
| Ayarlar | Anahtar geçmiyor | `sync_rejected` | eşitleme durumu: bilgisayar eşleşmeyi kapattı (401) |
| Ayarlar | Bilgisayar turu reddetti | `sync_error` | eşitleme durumu: köprü hatası (413 gibi) |
| Ayarlar | Ayarlar, Claude bağlantısı açık | `settings_duet` | Claude bağlantısı satırı |
| Ayarlar | Ayarlar, Claude bağlantısı kapalı | `settings_duet_closed` | Claude bağlantısı satırı |
| Ayarlar | Claude bağlantısı açık | `duet_open` | Claude bağlantısı: açık, kısaltılmış adres, Kopyala, son erişim |
| Ayarlar | Adres kopyalandı | `duet_copy` | Claude bağlantısı: Kopyala tam adresi panoya alır |
| Ayarlar | Claude bağlantısı açılıyor | `duet_pending_on` | Claude bağlantısı: açma isteği bilgisayara gidiyor |
| Ayarlar | Claude bağlantısı kapanıyor | `duet_pending_off` | Claude bağlantısı: kapatma isteği bilgisayara gidiyor |
| Ayarlar | İstek yeniden eşleştirme bekliyor | `duet_pending_key` | Claude bağlantısı: istek bekliyor, bilgisayar eşleşmeyi kabul etmiyor (401) |
| Ayarlar | Kapat, bilgisayar uyguladı | `duet_turn_off` | Claude bağlantısı: kapat dokunuşu, istek ve sonucu |
| Ayarlar | Claude bağlantısı kapalı | `duet_closed` | Claude bağlantısı: kapalı |
| Ayarlar | Tünel kapalı | `duet_tunnel` | Claude bağlantısı: köprü açık, Funnel kapalı ya da bilinmiyor |
| Ayarlar | Bilgi yok | `duet_unknown` | Claude bağlantısı: hâli bilgisayardan henüz gelmedi |
| Ayarlar | Claude bağlantısı, eşleşmemiş | `duet_unpaired` | Claude bağlantısı: telefon bilgisayarla eşleşmemiş |
| Ayarlar | Claude bağlantısı, bilgi eski | `duet_stale` | Claude bağlantısı: eşitleme gecikti, gösterilen hâl eski olabilir |
| Ayarlar | Bilgisayarda Tailscale çalışmıyor | `duet_err_tailscale` | Claude bağlantısı: hata tailscale |
| Ayarlar | Kurulum eksik | `duet_err_ranges` | Claude bağlantısı: hata ranges (duet.json'da aralık yok) |
| Ayarlar | Funnel komutu düştü | `duet_err_funnel` | Claude bağlantısı: hata funnel |
| Ayarlar | Açma isteğinin süresi doldu | `duet_err_expired` | Claude bağlantısı: hata expired (duetRequestHours) |
| Ayarlar | Köprü bu ayarı tanımıyor | `duet_err_unsupported` | Claude bağlantısı: hata unsupported (köprü eski sürümde) |
<!-- ekranlar: sonu -->

Ayrıca `verify.py` şu görüntüleri de üretir: on iki alan daha eklenmiş gök, "Yeni alan" dahil 25 yıldız (yerleşim kuralının sınaması) ve bütün veriler silindikten sonraki boş gök ile boş alan sayfası.

## İlk Takımyıldız yönü ile bu tasarım

|  önizlemesi | Bu tasarım |
|---|---|
| Yalnız gök, uyku kartı, ruh hali girişi ve ses ayarı | Bütün uygulama (yukarıdaki tablo) |
| Yıldıza dokunmak alt sayfa açar, basılı tutmak oturumu başlatır | Tek kural: dokunmak sayfayı açar, basılı tutmak asıl eylemi yapar (bitirmek de, su eklemek de) |
| Yedi alan yıldızı, pasif değerler altta bir satır | On üç alan yıldızı (Hobiler, Duş, Ev işi, Kilo ve kullanıcının kendi alanı dahil, örnek: Kahve) ve üç yıldızlık ikinci, küçük bir pasif takımyıldız; başlıkta Durum düğmesi |
| Çizgiler keyfî alan çiftleri arasında | Çizgiler yalnız kullanıcının seçtiği ilişkiler: Uyku ile Ruh hali, Ekran süresi ile Uyku, Adım ile Konum; çizgiye dokunmak ilişkinin ekranını açar (aşağıda, "Bağ ekranları") |
| Yeni alanın gökteki yeri belirsiz | Yerleşim kuralı (aşağıda); gökte her zaman bir sonraki alanın yerinde boş, kesik çizgili bir "Yeni alan" yıldızı durur |
| Alt sayfada bulanık zemin | İz'in kendi yüzeylerinde arka plan bulanıklığı yok: alt sayfalar düz koyu zemin (#110E20) ve ince bir üst çizgi (önizlemedeki bildirim çubuğu çizimi sistemindir) |
| Su "bardak" sayılır | Su ml ile, 200 / 330 / 500 ml hızlı düğmeleriyle (`tracking.md` bölüm 1) |
| Ruh hali bandı renk alanının uçlarına ulaşmıyordu | Bant palet C'nin bütün karesini taşır (köşeye sürükleme en uç rengi kaydeder) |
| Yedi ses | On iki ses: geri, kaydet, sil, ret ve bitti eklendi |

## Gök

- Üstte "İz", tarih ve ayar simgesi. Altında alan yıldızları; her yıldızın altında adı ve bugünkü kısa değeri ("yatakta 6 sa 26 dk", "1.600 ml", "bugün yok"). Ruh hali yıldızı günün son renginde parlar, bugün ölçüm yoksa içi boş halkadır; altında günün dört ölçümlük ritmi dört noktadır.
- Başlıkta tarihin altında "Durum" düğmesi (aşağıda, "Durum").
- Süren oturumun yıldızı büyür, artı biçimli ışık çizgileri yavaşça döner, altında "Yatıyorsun · 23:38'den beri" yazar. Uyku dışındaki oturumlar birlikte sürebilir (örnek: çalışırken kitap); o zaman iki yıldız birlikte döner ve bildirim çubuğunda her biri için ayrı bir kart durur (`two_sessions`, `two_cards`; `tracking.md` bölüm 2). Uyku başlayınca gök kararır, öteki yıldızlar "uykudan sonra" diye söner. Uyku bitince alttan soluk leylak bir şafak dalgası geçer.
- Alt takımyıldız "İz'in kendisi topladıkları": ekran süresi, adım, bildirim; dokunulunca sayfası açılır. Nabız İz'de yoktur: ne yıldızı ne çizgisi vardır.
- Gökte çok alan olunca bant aşağı uzar, pasif takımyıldız aşağı kayar ve gök dikey kaydırılır.

### Yeni yıldızın yeri

- **Girdi:** gökteki yıldızların yerleri ve etiket kutuları; yeni alanın adı. Bant: x 44-363, y 196-584 birim (üst sınır Durum düğmesinin altı, alt sınır etiketin pasif takımyıldızın başlığına değmeyeceği yerdir); aday ızgarası altıgen: satır aralığı 58, sütun aralığı 74, tek satırlar yarım sütun kayık.
- **Kutular:** yıldız kutusu merkezden ±14; etiket kutusu genişliği `max(46, ad uzunluğu × 7,4 + 14)`, yıldızın 16-50 altında (ruh halinde ritim noktalarıyla 98'e kadar).
- **Kural:** bir aday, her yıldıza uzaklığı en az 70 ise, kutularından hiçbiri başka bir yıldızın kutularıyla kesişmiyorsa ve her bağ çizgisine uzaklığı en az 40 ise (yıldızın dokunma alanı merkezden 38 birime uzanır; çizgiye basan parmak yıldıza değmesin) boştur. Boş adaylardan en yakın yıldızına en uzak olanı seçilir; eşitlikte daha yukarıdaki, sonra daha soldaki. Boş aday yoksa bant bir satır (58) uzar, pasif takımyıldız da o kadar aşağı kayar ve kural yeniden uygulanır.
- **Çıktı:** yeni yıldızın yeri. Boş "Yeni alan" yıldızı aynı kuralla bir sonraki yerde durur; alan oluşunca yıldız orada doğar (büyüyüp sönen bir ışık) ve "… gökte doğdu" yazar.
- **Sınama:** on iki alan daha eklenince gökte "Yeni alan" dahil 26 yıldız oldu, bant 1164'e uzadı (gök kaydırılır), yıldız ve etiket kutuları arasında çakışma yok (`local/designer/verify011.json`, `stress`). İlk on hazır alanın (Hobiler dahil) yerleri elle seçilmiştir; Duş, Ev işi, Kilo, Kahve ve sonradan eklenen her alan bu kuralla yer bulur. Elle seçilmiş yerler de bağ çizgilerine en az 40 birim uzaktır (doğrulama `star_line` ile ölçer).

### Hobiler'in görünüşü

Hobiler (`builtinKey = "hobby"`) bir oturum alanıdır ve elle kaydedilir; bu yüzden yıldızı üst banttaki öteki oturumların arasında durur, alt takımyıldızda değil (orası İz'in kendi topladıklarıdır).

| Özellik | Değer | Kural |
|---|---|---|
| Ad | Hobiler | Kullanıcının seçimi; çoğul ad tek alanın bütün hobileri kapsadığını söyler |
| Yer | x 196, y 348 (elle seçildi) | Uyku, Su, Yemek ve Kitap'ın arasındaki boşluk; her yıldıza en az 70, her bağ çizgisine en az 40 birim ("Yeni yıldızın yeri" kuralının sınırları) |
| Yıldız | 9 birim | Kitap, Yemek, Spor, Çalışma ile aynı |
| Renk | #F4D4FF, parıltı rgba(235,195,255,.45) | Soğuk beyaza yakın orkide; Konum'un pembesinden (#FFE3F1) ve Uyku'nun leylağından (#D4CEFF) ayrı tonda |
| Süren cümle | "Hobiyle uğraşıyorsun · 23:38'den beri" | Öteki oturumların kalıbı (`sessionVerb`) |
| Düğmeler | "Başla", "Bitir" | Öteki oturumlar gibi |
| Simge (Android alan listesi) | `TrackerIcon.STAR` | Var olan listeden; hiçbir hazır alan kullanmıyor; yeni simge gerekmez |

Nabız'ın yıldızı (x 168, y 752) ve Uyku ile arasındaki çizgi yoktur; kalan üç pasif yıldız yerinde durur, gökte üç çizgi kalır (`home`).

## Alan sayfaları

Her alanın sayfası aynı iskelettedir: üstte geri, alanın adı ve kayıt listesi simgesi; büyük yıldızı ve bugünkü değeri; asıl eylem düğmesi (alanın renginde), "Elle ekle", "Kayıtlar"; alana özgü analiz; bağlı olduğu ilişkiler; "CSV olarak dışa aktar".

**Tarih aralığı:** her grafiğin üstünde "14 gün · 30 gün · Hepsi · Aralık seç" durur. 45 günden uzun bir aralık haftalık çizilir: çizgi grafiklerinde haftanın boş olmayan günlerinin ortalaması, uyku ışınlarında haftanın ortalama yatış ve kalkışı (öğleden sonra ekseninde, gece yarısı kopmasın diye), ritim ızgarasında her ölçümün haftalık ortalama rengi; grafik "haftalık" diye işaretlenir. Bağ ekranları aralığın son 31 gününü satır satır gösterir. "Aralık seç" başlangıç ve bitiş günü çarkıyla bir alt sayfa açar (`range_sheet`); seçilen aralık o sayfanın bütün grafiklerine ve ortalamalarına uygulanır, kısayolda görünür ("4 Ara – 17 Ara"). Konumun kalış listesi ve Durum da aralık alır.

- **Uyku** ("Yattım" ve "Kalktım" yatma ve kalkma saatleridir; asıl uyku saatten gelir): iki ölçü her yerde ayrıdır. **Yatakta** elle oturumun süresidir, **uyku** saatin uyku kaydının süresidir (kaydın başından sonuna, gece içindeki uyanık dakikalar düşülür). Saatin kaydı yoksa uykunun yerinde "saat verisi yok" yazar. Sayfanın başında son gecenin uykusu büyük ("Uyku 5 sa 49 dk"), altında yatakta süre ve saatler; saat verisi yoksa yatakta süre büyük, "Uyku: saat verisi yok". Gece ışınları: soluk ışın yatakta geçen süre, içindeki parlak ışın saatin uykusu; parlak ışını olmayan gece saat verisi yoktur. Ortalamalar: uyku (saat verisi olan ana uykular), yatakta, uykuya dalma süresi (yatış ile saatin uykuya dalış anı arası). Ayrıca telafi uykusu ve şekerleme sayıları ve toplam süreleri, yarım oturum sayısı. Telafi uykusu, önceki uyanıştan en az 24 saat sonra yatılan ana uykudur (`tracking.md` "Telafi uykusu"); ışının üstünde turuncu bir noktayla işaretlenir, ortalamalara girmez. Şekerleme 3 saatten kısa uykudur, ışın olmaz. İkisinin de kaydı silinmez. Son gecenin saatten gelen uyku evreleri, uykuya dalış ve uyanış saati, gece uyanık dakikalar ve telefonun gece hareketi; saat verisi yoksa "Saat verisi yok: bu gece saatten uyku kaydı gelmedi". Göğün uyku yıldızı iki satır taşır: "yatakta 8 sa 14 dk" ve "uyku 7 sa 31 dk" ya da "uyku: saat verisi yok". Uyku kayıt satırı: yatış → kalkış, altında "uyku 5 sa 49 dk", "uyku: saat verisi yok", "telafi uykusu" ya da "şekerleme", sağda yatakta süre. Ana uyku ve şekerleme ayrımı: ortalamaya yalnız ana uykular girer, şekerleme günü açmaz (göğün yıldızı ve günün ritmi ana uykuya bağlı), sabahlanan gece kayıt olmadığı için ortalamayı düşürmez (eşik `tracking.md` bölüm 4'teki `mainSleepMinutes`, örnek 180).
- **Ruh hali:** bugünün dört ölçümü; son 14 günün ritmi (gün başına dört renk ve günün ortalama rengi); iki haftanın ortalama rengi. Hiçbir yerde sayı yok.
- **Su:** bugünkü ml, 200 / 330 / 500 ml düğmeleri, 14 günlük çizgi.
- **Yemek:** bugünün öğünleri kalemleriyle ("1 tabak makarna ≈ 320 g ≈ 506 kcal"), günün yaklaşık kalorisi, aralıktaki günlük kalori. Fotoğraf yok. Yemek oturumu bitince yemek girişi kendiliğinden açılır (aşağıda).
- **Hobiler** (oturum alanı, içinde tür yok): bütün hobiler için tek bir oturum alanı; içinde tür, seçim ya da etiket yoktur. Basılı tutarak başlar ve biter ("Başla", "Bitir"); sürerken gökte ve kartta "Hobiyle uğraşıyorsun · 23:38'den beri" yazar (`hobby_running`, `hobby_card`, `field_hobby_running`). Sayfası öteki oturumlar gibidir: bugün ve bu hafta, 14 günlük süre (`field_hobby`). Uyku sürerken başlamaz; Durum'a ve ilişkilere girmez (`status.md` bölüm 2, `tracking.md` bölüm 8). Görünüşü yukarıda, "Hobiler'in görünüşü".
- **Duş, Ev işi:** öteki oturumlar gibi: basılı tutarak başlar ve biter, kartı vardır, bugün ve bu hafta, günlük süre.
- **Kilo:** son ölçüm, aralıktaki ölçümlerin çizgisi; "Tartıldım" kilo girişini açar (0,1 ve 1 kg adımlarıyla, saatiyle). Boy ve doğum tarihi kayıt değildir, Ayarlar › Benim bilgilerim'dedir.
- **Kitap, spor, çalışma:** bugün ve bu hafta, 14 günlük süre.
- **Konum** (harita yok): şu anki ilçe ve il; "Kaldığın yerler": aralıkta kalınan her ilçe, ilinin adıyla, toplam süresi ve süreye göre bir çubukla, en uzun kalınan üstte; "İllere göre" toplam süreler; "Zaman Çizelgesi'ni içe aktar". Kalışlar Zaman Çizelgesi'nden gelir; "Kalınan yer ekle" ve "Elle ekle" il, ilçe, geliş ve ayrılış saatiyle bir kalış ekler (yıldıza basılı tutmak da). Kayıt satırı "Tepebaşı, Kayseri · 09:15 → 17:40 · 8 sa 25 dk".
- **Kendi alanın:** türüne göre bugünün girişi sayfanın üstündedir: Sayı "+1" (örnek Kahve, fincan), Süre "Süre gir" (5 dakikalık adımlarla), Puan beş düğme (1-5), Evet/Hayır "Bugün yapıldı", Seçim kendi seçenekleri (örnek: ev, ofis, kafe). Altında 14 gün (Sayı, Süre, Puan çizgi; Evet/Hayır nokta sırası; Seçim gün gün liste) ve alanın ayarları (ad, birim, arşivle).
- **Boş alan:** hiç kaydı olmayan alanın sayfası "Henüz kayıt yok" der, asıl eylemi ve "Elle ekle"yi gösterir, analizi göstermez.
- **Pasif alanlar (adım, ekran süresi, bildirim):** kaynağı yazan bir not ("İz bunu kendisi toplar: Health Connect · Mi Fitness"), 14 günlük çizgi; ekran süresinde açılma sayısı ve son ekran ile yatış arası. Her gün elle düzeltilebilir (aşağıda, "Kayıtlar").

## Yemek girişi ve katalog

Katalogdaki değerler örnektir ve önizlemede "örnek" diye işaretlidir; gerçek katalog `foods.json` ve kullanıcının satırlarıdır (`tracking.md` bölüm 1, "Yemek").

- **Yemek girişi** (`meal_new`, `edit_meal`, `end_meal`): başlangıç ve bitiş (yemek çoğu zaman sonradan girilir), "Ne yendi" kalemleri ve toplam ("≈ 640 kcal"), "Katalogdan ekle", "Katalogda yok", not. Kalem satırında miktar, birim, gram ve kalori; × kalemi çıkarır. En az bir kalem olmadan kaydedilmez.
- **Arama** (`food_search`, `food_search_fold`): yazdıkça süzer. Arama Türkçe harflere duyarsızdır: arananla yemeğin adı aynı biçimde katlanır (ı → i, ş → s, ğ → g, ü → u, ö → o, ç → c, â → a), "cay" Çay'ı, "kofte" Köfte'yi bulur. Eşanlamlar katalogdaki yemeğin `aliases` alanından gelir ("spagetti" → Makarna, satırda "eşanlam: spagetti" yazar); kullanıcının düzenlediği hazır yemek eşanlamlarını korur.
- **Sık kullanılanlar**: katalog açılınca aramanın altında, en çok eklenen altı yemek. Önizlemenin kuralı (architect'e girdi, gerçek kural onun): son 30 günün yemek kalemleri yemeğe göre sayılır, çok olan üstte, eşitlikte en son eklenen üstte; katalog dışı kalemler sayılmaz. Arama yazılınca bu bölüm gizlenir.
- **Katalogdan ekle** (`food_pick`): arama kutusu ve kategoriler (çorbalar, sebze yemekleri, kuru baklagiller, et ve tavuk, pilav ve makarna, hamur işleri, kahvaltılıklar, salatalar, tatlılar, meyveler, içecekler); her yemeğin altında ilk biriminin önizlemesi ("1 tabak ≈ 280 g ≈ 442 kcal"). kullanıcının düzenlediği hazır yemek "düzenlendi", eklediği "senin" işaretini taşır.
- **Birim ve miktar** (`food_item`): birimler (tabak, kase, su bardağı, büyük tabak, adet, dilim, yemek kaşığı; yemeğe göre), miktar 0,25 adımla, isteğe bağlı gram (tartıldıysa); canlı önizleme "1,25 tabak makarna ≈ 400 g ≈ 632 kcal".
- **Katalogda yok** (`off_catalog`): ad, birim, miktar, o miktarın tahmini kalorisi (kullanıcının tahmini); "Kataloğuma da ekle" açıksa yemek "Benim yemeklerim" kategorisine girer.
- **Yemek kataloğu** (Ayarlar › Sen › Yemek kataloğu; `catalog`, `catalog_edited`, `catalog_new`): kategoriye ve "Benim"e göre liste; yemek ekle; bir yemeği aç: ad, kategori, kalori (100 gramda ya da birim başına), birimler ve porsiyon gramları, birim ekle. Düzenlenmiş hazır yemekte üstte varsayılan değerler, altta "Varsayılana dön"; hazır yemek "Seçimde gizle" ile gizlenir, silinmez. "Değişiklik yalnız bundan sonraki kayıtlara uygulanır; eski yemeklerin kalorisi değişmez."

## Kayıtlar

- **Liste:** gün başlıklarıyla, en yenisi üstte. Satır: alanın küçük yıldızı, saat aralığı ya da değer, süre; altında ekleyen, not. Yarım oturum içi boş kesik halka ve "kalkış girilmedi · yarım oturum, süreye girmez"; gece yarısını geçen oturumda "ertesi gün"; yemek satırında kalemler ve kalori; ruh hali satırında renk ve "1. ölçüm" (sayı yok); içe aktarılan kayıtta "içe aktarıldı".
- **Süzgeç:** Tümü · Benim · Claude · İçe aktarılan (yalnız o alanda öyle kayıt varsa görünür).
- **Düzenleme ve elle ekleme:** alt sayfa. Zaman alanına dokununca gün, saat ve dakika çarkı açılır. Uyku, yemek ve kitap aralıkları birbiriyle ya da aynı alanın başka bir kaydıyla çakışırsa uyarı çıkar, kayıt yine alınır (`tracking.md` bölüm 2). Bitiş başlangıçtan önceyse Kaydet ret verir. Yemek kaydı yemek girişini açar (yukarıda); ruh halinde küçük bir renk alanı; kiloda kg adımları; suda ml düğmeleri; konumda yer adı ve son yerler; kendi alanında artı-eksi. Altta kimin eklediği: "Sen ekledin", "Dosyadan içe aktarıldı" ya da "Claude ekledi · köprüden, 17 Aralık".
- **Silme:** düzenleyicideki "Sil" → onay sayfası → silinir, "geri al" birkaç saniye kalır.
- **Kendiliğinden toplanan veriyi düzeltme** (`records_passive`, `passive_edit`, `passive_edited`, `passive_revert`): adım, ekran süresi ve bildirim sayısında liste günlere göredir; bir güne dokunmak düzeltme sayfasını açar: kaynağın değeri ("Kaynak (Health Connect · Mi Fitness): 8.419 adım"), düzeltilmiş değer için artı-eksi, "Kaydet". Düzeltilmiş gün listede kaynağın değeriyle birlikte "düzeltildi · kaynak 8.419 adım" diye görünür; grafikler ve Durum düzeltilmiş değeri kullanır, kaynağın değeri silinmez; "Kaynağın değerine dön" düzeltmeyi kaldırır. Saatin uyku kaydı da aynı biçimde düzeltilir (önizlemede çizilmedi). Düzeltmenin veri kuralı architect'in.

## İçe ve dışa aktarma

- **İçe aktar** (Ayarlar › Veri): uyku metni, Google Zaman Çizelgesi (kalışlar il ve ilçe olarak girer), yedekten geri yükleme. Konum metni içe aktarması yoktur: v0.2'nin elle konum kayıtları taşınmaz, il ve ilçe Zaman Çizelgesi'nden gelir. Dosya sistemin dosya seçicisiyle açılır. Önizleme sayfası ne bulunduğunu sayar (uyku metninde blok, tam ve yarım oturum, kendiliğinden çözülen gün kayması, okunamayan satır örneğiyle, zaten İz'de olan). İki seçenek: "Ekle" (aynı kayıtlar atlanır) ya da basılı tutarak "Değiştir" (o alanın kayıtları silinir, dosyadakiler yüklenir). Sonra ilerleme ve "İçe aktarıldı".
- **Geri yükleme:** yedeğin tarihi, alan ve kayıt sayısı; "şimdiki bütün verinin yerine geçer" uyarısı; "Önce yedek al"; basılı tutarak "geri yükle".
- **Dışa aktar:** tam yedek (bütün alanlar, kayıtlar, yemek kalemleri, katalog satırların ve bilgilerin) ya da seçilen alanların CSV'si (alan sayfasındaki "CSV olarak dışa aktar" o alan seçili açar). Hazırlanınca sistemin paylaşma penceresi açılır.
- Sayılar örnektir; uydurma veriden üretilmiştir.

## Ayarlar, hatırlatmalar ve izinler

- **Sıra:** Veri en üsttedir (içe ve dışa aktarma iki dokunuşta), sonra ses ve titreşim, hatırlatmalar, sen, bilgisayar, uygulama. En altta "veri bu telefonda ve yalnız senin bilgisayarında; İz başka hiçbir yere bağlanmaz" yazar.
- **Ses ve titreşim:** İz'in ses düzeyi (telefonun medya ses düzeyiyle birlikte; bırakınca deneme sesi çalar), dokunuş sesleri, titreşim.
- **Hatırlatmalar:** tek bir "Ruh hali bildirimleri" anahtarı ve ritmin çizgisi: son kalkış ve ondan 1,5, 5,5, 9,5, 13,5 saat sonraki dört bildirim; uyku sürerken gelmez, bir saat içinde ölçüm varsa o bildirim atlanır (`tracking.md` bölüm 4). Uyku kartı her zaman vardır.
- **Veri:** içe aktar, dışa aktar, verileri sil (bir alan ya da "Tüm veriler"; ne silineceğini yazan uyarı, "Önce yedek al", basılı tutarak sil). "Tüm veriler" bütün kayıtları ve kullanıcının kendi tanımladığı alanları siler, hazır alanlar boş kalır.
- **İzinler:** her iznin durumu ve ne için gerektiği: bildirimler, tam zamanlı alarmlar, fiziksel aktivite, kullanım verisi erişimi, bildirim erişimi, Health Connect (adım, uyku ve arka planda okuma ayrı ayrı; `tracking.md` bölüm 1, "İzinlerin istenmesi"). Eksik izne dokununca önce İz'in açıklama sayfası gelir ("Neden", "Ne saklanır", "Devam", "Şimdi değil"), sonra Android'in kendi ekranı. Fiziksel aktivite izni ayrıca ilk "Yattım"da bir alt sayfayla sorulur; reddedilirse uyku yalnız büyük hareketlerle kaydedilir, telefon bunu söyler ve izin satırı "reddedildi" der (`perm_first_sleep`, `perm_denied`).
- **Sen:** Benim bilgilerim (doğum tarihi, boy; tek değer, kayıt değil; `profile`) ve Yemek kataloğu.
- **Alanlar:** bütün alanların listesi, yeni alan (ad, tür: Sayı, Süre, Puan, Evet/Hayır, Seçim; Sayı için birim, Seçim için en az iki seçenek), kendi alanını yeniden adlandırma ve arşivleme. Hazır alanın adı ve türü değişmez. Yeni oturum alanı (başlat ve bitir) tanımlanamaz; mimaride yoktur.
- **Bilgisayar:** "Bilgisayarla son eşitleme: <zaman>" satırı, "Claude bağlantısı: <hâl>" satırı ve Claude köprüsü (aşağıda, "Bilgisayarla eşitleme" ve "Claude bağlantısı").
- **Claude köprüsü:** bilgisayarla son eşitlemenin zamanı (satırla aynı değer), köprünün ne yapıp ne yapamayacağı, Claude'un eklediği bütün kayıtlar alanlarıyla birlikte.

## Claude'un eklediği kayıt

Claude'un eklediği ya da düzelttiği her kayıt satırında yalnız şeftali renginde (#F6C9A8) dört köşeli küçük bir kıvılcım durur, sözcük yoktur; ekran okuyucu için "Claude ekledi" ya da "Claude düzeltti" etiketi taşır. Düzenleyicide kim eklediği ve düzeltmenin izi yazar ("Claude ekledi · köprüden, <gün>"); listede kıvılcım biçiminde bir süzgeç düğmesi vardır; Ayarlar › Claude köprüsü hepsini bir arada gösterir (`architecture/claude-bridge.md` bölüm 3). Kıvılcım, gökteki yıldızlardan biçimiyle (dört köşe) ve rengiyle (sıcak, öteki işaretler soğuk) ayrılır. Ruh hali satırlarında işaret yoktur, çünkü Claude ruh hali ekleyemez. Kullanıcı, Claude'un kaydını da düzenleyebilir ve silebilir.

Claude kullanıcının kayıtlarını da düzeltip silebilir. İzi: düzeltilen kaydın düzenleyicisinde "Claude düzeltti · <gün saat> · işlem <kimlik>" ve önceki hâli (`edit_claude`); Ayarlar › Claude köprüsü'nde "Claude'un düzelttiği ve sildiği" listesi, her satırda ne yapıldığı ve işlem kimliği (`bridge`). Geri alma bilgisayardaki köprüdedir (`architecture/claude-bridge.md` bölüm 2, "Kayıt yedekleme sistemi"): uygulama nasıl geri alınacağını söyler ("Claude'a 'r-8f2c işlemini geri al' de ya da bilgisayarda köprüden geri al"); uygulamada geri al düğmesi yoktur. Kıvılcım süzgeci Claude'un eklediği ve düzelttiği kayıtları birlikte gösterir.

## Bağ ekranları

Kullanıcının seçimi: ilişkiler gökteki çizgiden ve iki alanın sayfasının altındaki "Bağlar" satırından açılan bağ ekranlarında durur; alan sayfasında özet ve Durum'da ilişki cümlesi yoktur. Hesaplar `architecture/tracking.md` bölüm 8'dedir; burada görünüşleri yazılıdır.

- **Ortak:** üstte iki alanın yıldızları ve aralarında çizgi, aralık düğmeleri. Satırın tarihi kalkışın günüdür; gecesi olmayan gün "sabahladın" der. Uyku süresi saatin uykusudur; saat kaydı olmayan gece kesikli bir ışınla "saat verisi yok" der ve gruplara girmez; telafi uykusu ışının ucunda turuncu noktadır, gruplara ve ortalamalara girmez. Bir grup en az 3 gece ister (örnek), daha azında kesikli boş halka ve "az sabah" yazar. Ruh hali yalnız renktir. Karşılaştırma taşıyan her bölümün altında "Birlikte görülenler; biri ötekinin sebebi demek değildir." yazar. Aralığın son 31 günü satır satır.
- **Sabah rengi ve gece** (`link_morning_sleep`; gökteki Uyku-Ruh hali çizgisi): gecenin saat uykusuna göre üç grup (6 saatten az, 6-7 saat, 7 saat ve üstü), her grubun ortalama sabah rengi bir küre ve altında o sabahların küçük noktaları; altında gece gece ışın (soluk başı uykuya dalma) ve o sabahın ilk rengi; en altta "Uyku ve günün ritmi" satırı.
- **Uyku ve günün ritmi** (`link_day_rhythm`, `link_day_rhythm_sorted`; gökte çizgisi yok): gün gün ışın, üstünde gece hareketi çentikleri, uyku süresi ve günün dört rengi; "Tarihe göre" ya da "Uykuya göre" sıralanır. Altta en kısa ve en uzun üçte bir gecenin ertesi günlerinin dört ölçümlük ortalama rengi.
- **Son ekran ve uykuya geçiş** (`link_screen_sleep`): üstte ekran kapandıktan uykuya dalana kadar geçen sürenin ve yattıktan sonra ekranda geçen sürenin ortalaması, ekrana bakılan gece sayısı; gece gece "yatış · ekran kapandı · uyku" saatleri ve iki çubuk. "Yattım"a basmak da ekranı açtığı için son ekran uykuya dalıştan önceki son kapanıştır.
- **Adım ve yerler** (`link_steps_places`; takvim günü): gün gün adım, günün bütün ilçeleri iliyle ve süresiyle, yolda geçen süre; altta ilçeye göre ortalama adım (günün en uzun kalınan ilçesine).
- **Veri yokken:** önizlemede `linkEmpty`, `linkNoWatch`, `linkNoPerm` akışlarıyla; görüntüler `check/relations.py` çalışınca `shots/link_<kimlik>_<hâl>.png` olarak üretilir (`empty` kayıt yok, `nowatch` saat verisi yok, `noperm` izin yok). Kayıt yokken bölüm "Bu aralıkta uyku kaydı yok." (sabah ölçümü, kalış) der; izin yokken izin satırı ve "İzni aç" İzinler'e götürür; kalış yokken "Zaman Çizelgesi'ni içe aktar".

## Bilgisayarla eşitleme

Kullanıcının seçimi: Ayarlar'da "Bilgisayarla son eşitleme: <zaman>" satırı ve eşleşme durumu; bildirim yoktur. Eşitlemenin kendisi `architecture/claude-bridge.md` bölüm 7'dedir; burada görünüşü yazılıdır.

- **Satır** (Ayarlar › Bilgisayar, `settings_sync`): başlık "Bilgisayarla son eşitleme: " ve zaman ("bugün 23:32", "dün 08:10", "15 Aralık 22:04"); altında durumun kısa cümlesi; soldaki nokta durumun rengi. Dokununca "Bilgisayarla eşitleme" ekranı açılır.
- **Ekran** (`sync_*`): üstte iki yıldız, telefon ve bilgisayar; aralarındaki çizgi durumdur (düz: eşitlendi; kesikli: bekleniyor ya da ulaşılamıyor; ortası kopuk: anahtar geçmiyor; çizgi yok ve bilgisayar boş halka: eşleşmedi). Altında durumun adı ve cümlesi, "Durum" kartında son eşitleme, son deneme ve sonucu, başarısız denemede sonraki deneme, eşleşmenin bilgisayar adı ve günü; "Eşleştirme" ve "Ne gider, ne gelir" notları. Sürekli animasyon yoktur.
- **İz'in bildiği:** İz ağı yoklamaz, yalnız kendi turlarının sonucunu bilir (bölüm 7, "Arka planda"). Görünüm beş değerden türer: eşleşme zamanı (yoksa eşleşmemiş), son başarılı tur, son deneme, son denemenin sonucu, sonraki deneme. "Tailscale'e ulaşılamıyor" bu yüzden ayrı bir algı değil, bir deneme sonucudur: ad çözülemedi, bağlantı reddedildi ya da zaman aşımı. İz bunların hangisinin Tailscale'den, hangisinin bilgisayardan geldiğini ayırt edemez; metin ikisini birlikte söyler.
- **Gecikme eşiği:** son başarılı tur `syncStaleHours` (örnek 24) saatten eskiyse durum "uzun süredir eşitlenmedi" olur. Eşik yapılandırmadadır; anahtarı architect `tracking.json` `bridge` bölümüne ekler.

| Durum | Koşul | Renk ve çizgi | Satırın alt cümlesi | Ekranın başlığı |
|---|---|---|---|---|
| Eşleşmedi (`sync_unpaired`) | eşleşme yok | soluk; çizgi yok | USB ile bir kez eşleştirilir | Eşleşmedi |
| İlk tur bekleniyor (`sync_never`) | eşleşmiş, deneme yok | gri; noktalı | eşleşti; ilk tur birkaç dakika içinde | Eşleşti, ilk tur bekleniyor |
| Henüz eşitlenmedi (`sync_never_fail`) | eşleşmiş, başarılı tur yok, son deneme ulaşamadı | kehribar; kesikli | bilgisayara henüz ulaşılamadı | Eşleşti, henüz eşitlenmedi |
| Eşitlendi (`sync_ok`) | son deneme başarılı, eşikten yeni | açık yeşil; düz | Tailscale üzerinden | Eşitlendi |
| Ulaşılamıyor (`sync_ok_fail`) | son deneme ulaşamadı, son başarılı tur eşikten yeni | kehribar; kesikli | son deneme bilgisayara ulaşamadı | Son deneme ulaşamadı |
| Uzun süredir eşitlenmedi (`sync_stale`) | son başarılı tur eşikten eski | kehribar; kesikli | <süre> eşitlenmedi · son deneme ulaşamadı | <Süre> eşitlenmedi |
| Anahtar geçmiyor (`sync_rejected`) | son deneme HTTP 401 (`phone off` ya da yeni eşleştirme) | gül; ortası kopuk | yeniden eşleştirmek gerekiyor | Bilgisayar eşleşmeyi kabul etmiyor |
| Köprü hatası (`sync_error`) | son deneme 401 dışında bir HTTP reddi (403, 413, 5xx) | kehribar; kesikli | son deneme bilgisayarda hata verdi | Son tur tamamlanmadı |

Durum bu sırayla seçilir: eşleşme yok, 401, hiç deneme yok, 401 dışı HTTP reddi, hiç başarılı tur yok, eşik aşıldı, son deneme ulaşamadı, eşitlendi. Süre metni: 24 saatten azsa "<n> saattir", 24-47 saat "1 gündür", sonra "<n> gündür". Anahtar geçmiyorken sonraki deneme satırı yoktur.

- **Eşleştirme:** eşleştirme bilgisayardan, telefon USB'ye takılıyken köprünün `phone pair` komutuyla yapılır (bölüm 7, "Eşleştirme"); İz'de yazılan bir şey yoktur. Eşleşmemişken ekran bunun dört adımını sıralar (`sync_unpaired`). Eşleştirme geldiğinde İz açıksa ekran kendiliğinden döner ve fısıltı deneme turunun sonucunu söyler: "Bilgisayarla eşleşti · deneme turu tamam" (`done` sesi, `save` titreşimi; `sync_paired_now`) ya da "Eşleşti · deneme turu bilgisayara ulaşamadı" (`reject` sesi, `back` titreşimi; `sync_pair_fail`). Eşleşmişken not yeniden eşleştirmenin yolunu söyler.
- **Bilgisayarın adı:** ekranda eşleştirmedeki adın yalnız ilk parçası görünür (önizlemede `ev-bilgisayari`, örnek); ad eşleştirme deposundan okunur, APK'da ad ya da `.ts.net` geçmez (`claude-bridge.md` bölüm 7, sürüm denetimi ölçüt 5).
- **Ne gider, ne gelir:** turun içeriği ve anları (bölüm 7); süreler `tracking.json` `bridge` değerlerinden yazılır (önizlemede örnek: değişiklikten 2 dk sonra, açıkken dakikada bir, arka planda yarım saatte bir).
- **Görünümün istediği veri** ( sağlar): `pairedAt`, `pairedHostLabel`, `lastSuccessAt`, `lastAttemptAt`, `lastAttemptOutcome` (`ok`, `unreachable`, `rejected`, `httpError` ve kodu), `nextAttemptAt`.
- **Uygulamada değişecek metinler** (yeni kararla eskiyen): `ui/settings/HealthRationale.kt` "Okunan veri telefondan çıkmaz: İz'in internet izni yoktur." ve `ui/settings/SettingsPages.kt` Hakkında "veriler yalnız bu telefonda". Önizlemedeki karşılıkları: Ayarlar'ın alt notu, fiziksel aktivite izninin "Ne saklanır" metni ve ilk "Yattım" sorusu ("veri yalnız senin bilgisayarına gider").

## Claude bağlantısı

Kullanıcının seçimi: Duet bağlantısının adresi İz'de gösterilir ve "Kopyala" ile alınır; bağlantı İz'den açılıp kapanır. Adres kısaltılmış görünür ve son erişim saati sayfadadır (lead kısaltılmışı seçti: anahtar ekran görüntüsüne ve son uygulamalar küçük resmine girmez). Kuralın kendisi `architecture/claude-bridge.md` bölüm 7 "Claude bağlantısı İz'de"dedir; burada görünüşü yazılıdır.

- **Satır** (Ayarlar › Bilgisayar, "Bilgisayarla son eşitleme"nin altında; `settings_duet`, `settings_duet_closed`): başlık "Claude bağlantısı: " ve hâlin sözcüğü (açık, kapalı, açılıyor, kapanıyor, bilinmiyor, eşleşmedi); altında kısa cümle; soldaki nokta hâlin rengi (açık: Claude rengi; hata: kehribar; ötekiler soluk). Dokununca "Claude bağlantısı" sayfası açılır.
- **Sayfa** (`duet_*`): üstte iki yıldız, bilgisayar ve Claude; aralarındaki çizgi tüneldir (düz: açık; kesikli: istek yolda; noktalı: bilgi yok; çizgi yok ve Claude boş halka: kapalı ya da eşleşmemiş). Altında hâlin adı, cümlesi ve düğmeler; hata varsa kehribar kenarlı "Son istek uygulanamadı" kartı; açıkken "Bağlantı adresi" kartı; "Durum" kartında bekleyen istek, son erişim ve bilgisayardan son bilginin anı; en altta "Nasıl çalışır" notu. Sürekli animasyon yoktur.
- **Aç ve kapat bir istektir:** dokunuş hâli hemen değiştirmez; sayfa "Açılıyor" ya da "Kapanıyor" olur, istek bir sonraki turda bilgisayara gider, sonucu dönen tur gösterir (`duet_turn_off`: "Claude bağlantısı kapandı" fısıltısı, `done` sesi, `save` titreşimi). Bekleyen istekte ters düğme "Vazgeç, kapalı kalsın" ya da "Vazgeç, açık kalsın"dır (son dokunuş geçerlidir). Bilgi yokken iki düğme birden sunulur. Eşleşmemişken düğme yoktur, "Bilgisayarla eşitleme" sayfasına götüren düğme vardır; bilgisayar eşleşmeyi kabul etmiyorken de bu düğme eklenir.
- **Adres:** yalnız açıkken; bilgisayar adının ilk etiketi ve anahtarın ilk dört harfi (önizlemede `ev-bilgisayari…/mcp/Ab3x…`, örnek), "Plex Mono" yazıyla. "Kopyala" tam adresi panoya alır, fısıltı "Bağlantı adresi panoya alındı" der ve adresi yazmaz (`duet_copy`). Önizlemede tam adres sayfaya hiç girmez; `duet_open`'ın denetimi sayfada `ts.net` olmadığını ölçer.
- **Son erişim:** köprünün `lastAccessAt`'i; yalnız Claude'un başarılı bağlantıları; yoksa "henüz yok", açık satırda "Claude henüz bağlanmadı".
- **Bilgi eski:** eşitleme bayatsa (`syncStaleHours`) cümleye "Bu bilgi <an> tarihli; <süre> eşitlenmedi, şimdiki hâl farklı olabilir." eklenir, satıra "· bilgi eski" (`duet_stale`).

| Hâl | Koşul (ilk uyan) | Satırın sözcüğü ve cümlesi | Sayfanın başlığı | Düğme |
|---|---|---|---|---|
| Eşleşmedi (`duet_unpaired`) | eşitleme eşleşmemiş | eşleşmedi · önce bilgisayarla eşitleme kurulur | Eşleşmedi | Bilgisayarla eşitleme |
| İstek bekliyor (`duet_pending_on`, `duet_pending_off`, `duet_pending_key`) | bekleyen istek var | açılıyor ya da kapanıyor · istek bilgisayara gidiyor (401'de "bekliyor · yeniden eşleştirmek gerekiyor") | Açılıyor ya da Kapanıyor | Vazgeç |
| Bilgi yok (`duet_unknown`) | `duetSeenAt` yok | bilinmiyor · bilgi bilgisayardan henüz gelmedi | Bilgi yok | Bağlantıyı aç, Kapat |
| Açık (`duet_open`) | açık, Funnel açık, adres var | açık · son erişim <an> | Açık | Bağlantıyı kapat |
| Kapalı (`duet_closed`, `duet_tunnel`) | değilse; köprü açık ama Funnel kapalıysa "tünel kapalı" | kapalı · Claude internetten ulaşamaz (ya da tünel kapalı) | Kapalı | Bağlantıyı aç |

Bekleyen isteğin cümlesi eşitlemenin seviyesinden gelir: anahtar geçmiyorsa "istek yeniden eşleştirmeden sonra gider", son deneme ulaşamadıysa "ulaşınca uygulanır", değilse "bir sonraki eşitleme turunda bilgisayara gider".

| Hata kodu | Satırda ("son istek uygulanamadı · ...") | Kartın cümlesi |
|---|---|---|
| `tailscale` (`duet_err_tailscale`) | Tailscale | Bilgisayarda Tailscale çalışmıyor ya da oturumu kapalı; köprü son isteği uygulayamadı. |
| `ranges` (`duet_err_ranges`) | kurulum eksik | Köprünün ayarında Claude'un adres aralıkları yok; bilgisayarda kurulum komutu (setup) bir kez çalışınca açılır. |
| `funnel` (`duet_err_funnel`) | Funnel | Bilgisayar Funnel komutunu çalıştıramadı; ayrıntısı köprünün kaydında. |
| `expired` (`duet_err_expired`) | süresi doldu | Açma isteği `duetRequestHours` (örnek 24) saat içinde ulaşamadı ve düştü. |
| `unsupported` (`duet_err_unsupported`) | köprü eski | Bilgisayardaki köprü bu ayarı tanımıyor; o zamana kadar bilgisayardaki komutlarla. |

Hata kodu temel hâlin yanında gösterilir ve sonraki dokunuşa kadar kalır; eşleşmemişken gösterilmez. Kartın cümleleri isteğin yönünü söylemez, çünkü `funnel` ve `tailscale` açmada da kapatmada da gelebilir.

- **Görünümün istediği veri** (bölüm 7 "İz'de saklanan"): eşitlemenin olguları ve seviyesi, `duetOpen`, `duetFunnel`, adresin varlığı ve ilk dört harfi, `duetLastAccessAt`, `duetSeenAt`, `duetRequestWant`, `duetRequestAt`, `duetResult`.

## Durum

Göğün başlığındaki "Durum" düğmesi genel durumu açar (`status`). Hesap `architecture/status.md`'dedir: her boyut ve genel durum için yedi hâlden biri (`belirgin düşük`, `düşük`, `olağan`, `iyi`, `belirgin iyi`, `öğreniyor`, `veri yok`), bir yön ve bir neden cümlesi gelir (bölüm 4, 5). Renk ve parlaklık eşlemesi bu tasarımındır. Önizlemedeki durumlar örnektir ve öyle işaretlidir.

| Hâl | Görünüş | Renk | Parlaklık (0-1) |
|---|---|---|---|
| belirgin iyi | parlak, geniş ışımalı soğuk ışık | #F6F4FF | 1 |
| iyi | parlak soğuk ışık | #E2DEFF | 0,8 |
| olağan | orta parlaklıkta nötr ışık | #D6D2EA | 0,56 |
| düşük | soluk, sıcak ışık | #FFC79E | 0,36 |
| belirgin düşük | çok soluk, daha sıcak ışık | #FF9F78 | 0,2 |
| öğreniyor | içi boş, kesik çizgili halka | — | — |
| veri yok | içi boş, ince düz halka | — | — |

Parlaklık ışığın saydamlığını (0,4 + 0,6 × parlaklık) ve ışımasının büyüklüğünü belirler. Böylece iyi gidiş "açık ve serin", dikkat isteyen "soluk ve sıcak" görünür; yalnız renge bakmayan biri de parlaklıktan okur.

- **Gök:** üstteki küçük gökyüzü genel durumun hâlini taşır: parlak hâlde yıldızlar parlak ve bulutsu ince, düşük hâlde gök puslu. Altında genel hâl ve cümlesi.
- **Cümle yalnız konuşan ölçüyü anar** (lead kararı, 2026-12-18): yatakta geçen süre Durum'un ölçüsü değildir; Dinlenme'nin ölçüleri saatin uyku süresi, kalkış, yatış, uykuya dalma ve gece hareketidir. Örnek: "Son 3 gecede saate göre her zamankinden 1 saat az uyudun." Bütün cümlelerin önerilen metni `status_texts.json` ve `status_texts.md`'dedir.
- **Boyutlar:** Dinlenme, Ritim, Hareket, Denge (`status.md` bölüm 2; nabız İz'de olmadığı için Toparlanma boyutu yoktur); her birinde ışık, hâlin adı, yön oku (▲ her zamankinden yukarı, ▼ aşağı; konuşan ölçünün ayrıldığı yön) ve neden cümlesi. Cümleler `status.md` bölüm 5'in kalıplarıdır: fiziksel ölçüler miktar taşıyabilir ("Son 3 gecede her zamankinden 1 saat az uyudun."), ruh halinden gelen cümle hiç miktar taşımaz; puan ve sapma sayısı yoktur. "Veri yok" sebebini anar ("Health Connect'te bu veriyi okuma izni yok.").
- **Günlere göre genel durum:** aralıktaki her günün genel hâli küçük bir ışık olarak (45 günden uzunsa haftalık); kayıtların ilk dört haftası "öğreniyor" halkasıdır (`status.md` bölüm 7: geçmiş bir günün durumu aynı hesapla bulunur).
- **Hâller:** yedi hâlin anahtarı ekranın altında durur.

## Sistemin çizdiği ekranlar

Şunları Android çizer; önizlemedeki görünüşleri Android 15'e benzetilmiş çizimlerdir ve HyperOS'ta farklı olabilir: bildirim çubuğu ve kartın kendisi, ruh hali bildirimi, fiziksel aktivite izin penceresi, kullanım verisi ve bildirim erişimi ayar ekranları, Health Connect izin ekranı, dosya seçici, paylaşma penceresi. Uygulamanın denetiminde olan yalnız şunlardır: kartta küçük simge, vurgu rengi (`setColor`), ön plan servisi kartında renkli zemin (`setColorized`; HyperOS'ta görünüp görünmediği ölçülmedi), başlık, metin, en çok üç düğme, süreyi canlı sayan kronometre (`setUsesChronometer`), kapanmazlık.

## Renk ve yazı

- **Zemin:** mürekkep moru #05040A → #08061A, yıldız tozu ve mor (#5A46BE, %16) ve camgöbeği (#286E96, %10) bulutsu lekeleri; sayfalar aynı göğün %62 karartılmış hâli üstünde. Panel #0E0C1A, alt sayfa #110E20, çizgiler leylak %9.
- **Alan renkleri** (soğuk beyaza yakın, yıldız gibi): uyku #D4CEFF, ruh hali günün rengi, su #A6E0FF, kitap #FFECCC, yemek #FFD0C2, spor #C4FFE2, çalışma #D3E6FF, konum #FFE3F1, kahve #F3DCC4, hobi #F4D4FF, ekran ve bildirim #DCD8F5, adım #E2F5D8; yeni alanlar sekiz renklik bir sıradan alır. Vurgu leylak #CFC8FF, uyarı #FFD9A8, silme #FFB4BD, Claude #F6C9A8; metin #ECEBF5.
- **Ruh hali:** palet C, `android/app/src/main/kotlin/io/github/kaptanlimonata/iz/domain/Mood.kt` `MoodPalette` ile aynı eşleme (ton valansla 0°-135°, doygunluk 0,85, parlaklık uyarılmayla 0,40-1,00); renk alanı kenarlarda v0.2'deki dört sözcüğü soluk taşır (kalır).
- **Yazı:** Barlow Condensed SemiBold (başlıklar, alan adları, büyük değerler), Barlow Regular ve SemiBold (metin). Sistem ekranlarının çiziminde IBM Plex Sans.

## Hareket

Süreler anlamına göre: geri bildirim 100-150 ms, durum değişimi 150-300 ms, sayfa geçişi 300-500 ms, odak anı 500-800 ms; çıkış girişten hızlı, eğri `cubic-bezier(.16,1,.3,1)`.

- **Odak anı:** tutuşma (0,7 sn ışık toplanması, 0,5 sn genişleme); gecenin çökmesi 1,6 sn, şafak dalgası 3,2 sn; yeni yıldızın doğuşu 1,4 sn.
- **Sayfa:** yıldızdan açılırken %104'ten küçülerek ve belirerek 0,42 sn; geri giderken 0,22 sn'de söner. Alt sayfa 0,42 sn'de alttan girer.
- **Ruh hali:** 0,6 sn yakınlaşma; kaydedilen renk gökteki ruh hali yıldızına 0,8 sn'de uçar.
- **Onay:** basılı tutma düğmesi 1,4-1,6 sn'de doğrusal dolar, dolarken tıkırtı sesi.
- Android'in "Animasyonları kaldır" ayarı açıksa hareketler kısa geçişe iner, renk ve parlaklık değişimi kalır (önizlemede `prefers-reduced-motion`).

## Ses

Bütün sesler `tools/sound/` içindeki Rust programıyla, örneksiz, koddan üretilir: uyumsuz kısmi tonlu cam çanları (D majör pentatonik), iki operatörlü FM, kısa yüksek yıldız tozu taneleri, sekiz hatlı geri beslemeli gecikme ağı yankısı (parlak, 2,5-8 sn). Dil: ses sentezi örnek başına binlerce işlem yapan, hız isteyen bir iştir; global kural gereği hızlı dil seçildi. Program yalnız standart kütüphaneyi kullanır, internetsiz derlenir. Her ses kendi adından tohumlanan bir rastgele sayı üreteci kullanır, saat okunmaz: aynı kod aynı baytları üretir.

```
cd tools/sound
CARGO_TARGET_DIR=../../local/designer/target cargo build --release --offline
../../local/designer/target/release/iz-sound.exe ../../design/iz2
```

"Dokunuş sesleri" kapalıyken `tap`, `tick`, `open` ve `back` çalmaz; öteki sesler çalar.

**Yükseklik kuralı** (tepe düzeyi): dokunuş -24 dBFS, geri -26, alan gezinme -32, açılış ve ret -18, kaydet -12, sil -14, önemli anlar -3 ile -6 arası. Tasarım isteğindeki "dokunuşta çok hafif, önemli anlarda belirgin" böyle sayıya döner. Çalınan düzey: dosya × İz ses ayarı × telefonun medya ses düzeyi. Hiçbir sürekli ortam sesi ya da uğultu yoktur; ses yalnız bir anı karşılar.

| Ad | An | Süre |
|---|---|---|
| `tap` | dokunuş | 1,14 sn |
| `tick` | basılı tutma başlangıcı, renk alanında gezinme, çarkın dönmesi, onay dolarken | 0,59 sn |
| `open` | sayfa, alt sayfa, bildirim çubuğu açılışı | 1,65 sn |
| `back` | geri, kapat, geri al | 1,24 sn |
| `save` | kayıt eklendi ya da güncellendi, kalem eklendi, izin verildi | 2,82 sn |
| `delete` | kayıt silindi, basılı tutarak onaylanan silme ya da değiştirme | 2,52 sn |
| `reject` | uyku sürerken kilitli alan, geçersiz form | 1,30 sn |
| `done` | içe aktarma bitti, dışa aktarma paylaşıldı, yeni yıldız doğdu | 4,16 sn |
| `start` | oturum başladı | 6,12 sn |
| `end` | oturum bitti | 7,04 sn |
| `mood` | ruh hali kaydedildi | 6,77 sn |
| `notify` | bildirim, ses ayarının deneme sesi | 4,79 sn |

Dosyalar `constellation/sounds/`, 44,1 kHz, 16 bit, stereo WAV, toplam 7,1 MB. Uygulamaya girecek OGG Vorbis kopyaları `handoff/sounds/`'tadır (toplam 668 356 bayt; `tools/sound/to-ogg.ps1` çevirir, aynı WAV aynı OGG'yi verir); `SoundPool` ile `USAGE_MEDIA` öznitelikli çalınır, böylece telefonun medya ses düzeyine bağlı kalır.

**Teslim paketi:** renk, yazı, boşluk, köşe, ışıma, hareket ve titreşim belirteçleri, bileşenler, ekran geçişleri, sesler ve yazı tipleri `handoff/`'tadır (`handoff/README.md`).

## Titreşim

`VibrationEffect.createWaveform(timings, amplitudes, -1)` biçiminde; süre ms @ şiddet 0-255, `·` bekleme. 13T'nin şiddet denetimi (`Vibrator.hasAmplitudeControl()`) ölçülmedi; yoksa şiddetler yok sayılır, süreler kalır. Ayarlardaki "Titreşim" kapalıyken hiçbiri çalmaz.

| An | Desen |
|---|---|
| dokunuş | 8@60 |
| alan gezinme, çark | 4@40 |
| açılış | 12@80 |
| geri | 6@40 |
| basılı tutma başlangıcı, onay dolarken | 10@50 · 10@40 |
| kaydet | 14@120 ·40 22@170 |
| sil | 40@200 ·60 18@90 |
| bitti | 20@120 ·50 20@160 ·50 40@230 |
| oturum başladı | 18@90 ·70 26@160 ·70 60@255 (yükselen üç vuruş) |
| oturum bitti | 60@220 ·90 26@120 ·90 14@60 (inen üç vuruş) |
| ruh hali kaydı | 30@150 ·50 120@60 |
| bildirim | 40@180 ·120 40@180 |
| ret | 14@200 ·50 14@200 |

## Compose'da ve maliyet

- Gök bir kez bitmap'e çizilir (yıldız tozu, bulutsu); sayfaların zemini aynı bitmap'in karartılmışıdır. Yıldızlar `Canvas` üzerinde `drawCircle` ve radyal gradyan fırçasıyla; ışıma gölge bulanıklığı değil gradyandır.
- Sürekli animasyon yalnız süren oturumun dönen ışık çizgileridir (24 sn'lik döngü, yalnız ekran açıkken).
- İz'in kendi yüzeylerinde arka plan bulanıklığı (`RenderEffect` blur) yok. Ruh hali bulutsusunun yumuşaklığı küçük bir bitmap'in büyütülmesiyle elde edilir (önizlemede `blur(14px)`; uygulamada bulanıklık hesabı gerekmez).
- Grafikler `Canvas` çizimidir; konum yalnız liste ve çubuktur, harita çizilmez.
- Bildirim çubuğu, izin pencereleri, dosya seçici ve paylaşma penceresi sistemindir; İz yalnız onları çağırır.

## Yazı tipleri ve lisanslar

Hepsi bu klasörde yerel dosyadır, uygulamaya gömülebilir, internetsiz çalışır; lisans metinleri `fonts/` içindedir. Bilgisayarda bulunan kopyalardan alındı, internetten indirilmedi.

| Yazı tipi | Dosya | Lisans | Kullanım |
|---|---|---|---|
| Barlow Regular, SemiBold | `fonts/Barlow-*.ttf` | SIL Open Font License 1.1 (`OFL-Barlow.txt`) | uygulama metni |
| Barlow Condensed SemiBold | `fonts/BarlowCondensed-SemiBold.ttf` | SIL OFL 1.1 (`OFL-Barlow.txt`) | başlıklar, alan adları |
| IBM Plex Sans (değişken), IBM Plex Mono Light | `fonts/IBMPlex*.ttf` | SIL OFL 1.1 (`OFL-IBMPlex.txt`); v0.2'de zaten gömülü | yalnız önizlemenin kendi paneli ve sistem ekranlarının çizimi |

## Başvuru dizininden farkı

Başvurulan bir oyun projesi yalnız okundu; ondan görsel, ses, kod ya da metin alınmadı (bu klasör ve `tools/sound` ile karşılaştırma kanıtı: aynı içerik ve aynı ad yok; ortak sözcük dizileri yalnız genel CSS ve JS kalıpları). Oyunun lacivert zemindeki amber ışığı, iç içe halkaları ve girdabı, tırnaklı yazıyla geniş aralıklı büyük harf ikilisi ve sürekli uğultusu burada yoktur: mürekkep moru gök, soğuk yıldızlar, Barlow ve yalnız anları karşılayan yankılı cam sesleri vardır.

## Başvurulan skill'ler

- `impeccable-cli-v4.9.1/skill/reference/animate.md`: tek bir odak anı (tutuşma), sürelerin anlama göre seçilmesi, çıkışın girişten hızlı olması, azaltılmış hareket yolu.
- `impeccable-cli-v4.9.1/skill/reference/android.md`: sistemin "Animasyonları kaldır" ayarına uyma. Material bileşenlerini zorunlu sayan kuralı kullanıcının "bambaşka bir uygulama" isteğiyle çeliştiği için alınmadı; proje kuralı geçerlidir.

## Önizlemenin sınırları

- Değerler örnektir; konum kalışları uydurmadır; yemek kataloğunun değerleri, eşanlamlar ve Durum'un hâlleri örnektir. Bağ ekranlarındaki gece hareketi, yattıktan sonra ekranda geçen süre örnek veridir.
- Bilgisayarda titreşim denenemez; desenler panelde yazılı ve çerçeve sarsıntısıyla gösterilir.
- Tarayıcı ses dosyalarını ilk çalışta yükler; önizleme ilk dokunuşta her sesi bir kez sessizce başlatıp durdurur ki ilk sesler gecikmesin. Uygulamada sesler `SoundPool` ile açılışta belleğe yüklenir, bu gecikme yoktur.
- Önizleme ekranı 407 × 904 birimdir (kural: 13T için üreticinin yazdığı 1220 × 2712 piksel, yoğunluk 3,0 ile bölünür; ikisi de ölçülmedi).
- Sistemin çizdiği ekranlar yukarıdaki bölümde sayılmıştır.
- Eşitleme ekranının durumları önizleme masasındaki `sync_*` akışlarıyla seçilir; zamanlar ve bilgisayarın adı örnektir. Tur önizlemede çalışmaz.
- Claude bağlantısının hâlleri `duet_*` akışlarıyla seçilir; adres, anahtarın ilk harfleri ve zamanlar örnektir. Önizlemede dokunuştan sonraki tur, eşitleme sağlıklıysa 0,9 sn sonra uygulanır; panoya gerçekten bir şey yazılmaz.

## Kullanıcının kararları

Önizlemeyle sorulan yedi görünüm sorusunun cevapları:

| Soru | Karar | Tasarımda |
|---|---|---|
| Genel onay | Onaylandı | Bu not |
| Ruh hali alanındaki dört sözcük | Kalır | "Ruh hali" |
| Claude'un kaydının görünüşü | B: yalnız kıvılcım, sözcüksüz | "Claude'un eklediği kayıt" |
| Konum | Harita yok; il, ilçe ve kalınan süre | "Alan sayfaları", Konum |
| Kendiliğinden toplanan veri | C: elle düzeltilebilir, kaynağa dönülür | "Kayıtlar" |
| Claude'un işlemini geri almak | A: bilgisayardaki köprüden | "Claude'un eklediği kayıt" |
| Durum'un dili | A: her boyut ışık ve cümle (dört boyut) | "Durum" |
| Alanlar arası ilişkiler | Gökte çizgi ve bağ ekranı; `tracking.md` bölüm 8'in dört ilişkisi; alan sayfasında özet, Durum'da "Birlikte görülenler" ve yeni ilişki yok | "Bağ ekranları" |
| Nabız ve hobiler | Nabız İz'de yok, verisi yedekte kalır; yerine tek bir oturum alanı, adı "Hobiler", içinde tür yok | "Alan sayfaları", Hobiler; "Hobiler'in görünüşü" |
| Eşitlemenin görünmesi | a: Ayarlar'da "Bilgisayarla son eşitleme" satırı; bildirim yok | "Bilgisayarla eşitleme" |
| Claude bağlantısı İz'de | Adres ve Kopyala, aç ve kapat ikisi birden; adres kısaltılmış (lead'in seçimi); son erişim saati sayfada | "Claude bağlantısı" |
