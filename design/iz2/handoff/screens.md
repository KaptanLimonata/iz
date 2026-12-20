# Ekranlar ve geçişler

Bu dosya `node design/iz2/handoff/build.js` ile üretilir. Ekran listesi önizlemenin envanteridir (`constellation/inventory.js`); görüntüler bu dışa aktarımda yoktur; her ekran önizlemede `constellation/index.html#run=<kimlik>`.

## Geçişler

| Nereden | Nereye | Nasıl | Hareket (tokens.json motion) |
|---|---|---|---|
| Gök | Alan sayfası | yıldıza dokunma | pageEnter (sayfa %104'ten küçülerek belirir) |
| Gök | asıl eylem (oturum, su, kahve, ruh hali, kilo, kalış) | yıldıza 0,7 sn basılı tutma | gather, sonra start/end sesi ve titreşimi |
| Gök | Bağ ekranı | bağ çizgisine dokunma | pageEnter |
| Alan sayfası | Bağ ekranı | 'Bağlar' satırı | pageEnter |
| Sabah rengi ve gece | Uyku ve günün ritmi | ekranın altındaki satır | pageEnter |
| Gök | Ayarlar | ayar simgesi | pageEnter |
| Gök | Durum | 'Durum' düğmesi | pageEnter |
| Gök | Yeni alan | boş 'Yeni alan' yıldızı | pageEnter; oluşunca göğe dönüş ve starBorn |
| Gök | Bildirim çubuğu | üst kenardan aşağı çekme | sistem |
| Ruh hali bildirimi | Ruh hali girişi | bildirime dokunma | moodOpen |
| Ruh hali girişi | Gök | Kaydet | moodFly (renk ruh hali yıldızına uçar) |
| Alan sayfası | Kayıtlar | 'Kayıtlar' ya da liste simgesi | pageEnter |
| Alan sayfası | Düzenleyici (alt sayfa) | 'Elle ekle' | sheet |
| Alan sayfası | Aralık seç (alt sayfa) | aralık çubuğu 'Aralık seç' | sheet |
| Kayıtlar | Düzenleyici (alt sayfa) | satıra dokunma | sheet |
| Düzenleyici | Silme onayı (alt sayfa) | 'Sil' | sheet; silinince 'geri al' fısıltısı (whisper) |
| Yemek sayfası / yemek bitince | Yemek girişi | 'Elle ekle' ya da oturum bitişi | pageEnter |
| Yemek girişi | Katalog | 'Katalogdan ekle' | pageEnter |
| Katalog | Birim ve miktar (alt sayfa) | yemeğe dokunma | sheet; 'Ekle' ile yemek girişine dönüş |
| Ayarlar | İçe aktar, Dışa aktar, Verileri sil, Yemek kataloğu, Bilgisayarla eşitleme, Claude köprüsü, İzinler, Alanlar | satır | pageEnter |
| bilgisayardaki eşleştirme (USB, pair yazması) | Bilgisayarla eşitleme (durum değişir) | İz açıkken deneme turunun sonucu | fısıltı; done sesi ve save titreşimi ya da reject sesi ve back titreşimi |
| İçe aktar | Dosya seçici (sistem) → Önizleme → İlerleme → Bitti | seçenek, dosya, 'Ekle' ya da basılı tutarak 'Değiştir' | pageEnter, holdConfirm |
| İzinler | Açıklama → sistemin izin ekranı | eksik izin satırı, 'Devam' | pageEnter, sistem |
| herhangi bir sayfa | bir önceki | geri oku | pageExit (back sesi) |

## Ekranlar (132)

| Grup | Ekran | Kimlik | Kapsadığı iş |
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
