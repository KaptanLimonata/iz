# Takımyıldız teslim paketi

Bu klasör onaylanan Takımyıldız tasarımını Jetpack Compose'a geçirmek için gerekenleri bir arada tutar. Tasarımın kendisi ve kararların gerekçesi `design/iz2/README.md`'de, çalışan önizleme `design/iz2/constellation/index.html`'dedir. Bir değer bu paketle önizleme arasında farklıysa önizleme doğrudur ve paket yeniden üretilir.

| Dosya | İçerik |
|---|---|
| `tokens.json` | Renkler, alan renkleri ve gökteki yerleri, ruh hali paleti, yazı ölçeği, boşluklar, köşe yarıçapları, dokunma ölçüleri, ışıma, hareket (süre ve eğri), titreşim desenleri (`VibrationEffect` dizileri ve Kotlin satırı), sesler, Durum hâllerinin renk ve parlaklığı, yeni yıldızın yerleşim sayıları |
| `components.md` | Bileşenler, ölçüleri ve hâlleri: yıldız, sayfa başlığı, kart, alt sayfa, liste satırı, bağ ekranının parçaları, eşitleme çifti, kıvılcım, aralık seçici, Durum ışığı, düğmeler, fısıltı, ruh hali alanı |
| `screens.md` | Ekranlar arası geçişler ve 132 ekranın listesi (görüntüler bu dışa aktarımda yoktur; `check/verify.py` çalışınca üretilir) |
| `sounds/` | 12 ses, OGG Vorbis (uygulamaya girecek biçim) |
| `fonts/` | Uygulamaya gömülecek yazı tipleri ve lisansları |
| `build.js` | `tokens.json` ve `screens.md`'yi önizlemenin kaynağından üretir ve karşılaştırır |

## Üretmek ve denetlemek

```
node design/iz2/handoff/build.js
powershell -File tools/sound/to-ogg.ps1
```

`build.js` alan renklerini, titreşim desenlerini, Durum hâllerini ve yerleşim sayılarını doğrudan `constellation/data.js` ve `constellation/app.js`'ten okur. CSS'ten gelen her belirteci `constellation/style.css`'teki kuralıyla (seçici, özellik, değer) karşılaştırır; eşleşmeyen varsa "MISMATCH" yazar ve 1 ile çıkar. `to-ogg.ps1` `design/iz2/constellation/sounds/*.wav`'ı ffmpeg ve libvorbis ile çevirir (`-q:a 5`, üst bilgisiz, sabit akış numarası); aynı WAV aynı OGG'yi verir. WAV'ları `tools/sound/` üretir (`design/iz2/README.md`, "Ses").

## Compose'a geçerken

- **Birim:** önizlemenin 1 birimi 1 dp'dir (ekran 407 × 904 dp). Yazı boyutları sp'dir.
- **Işıma:** gölge bulanıklığı değil, `drawCircle` ile radyal gradyandır (`tokens.glow`). Arka plan bulanıklığı (`RenderEffect` blur) kullanılmaz.
- **Gök:** bir kez bitmap'e çizilir ve sayfaların zemininde karartılarak yeniden kullanılır. Sürekli animasyon yalnız süren oturumun dönen ışık çizgileridir; yalnız ekran açıkken çalışır.
- **Titreşim:** `tokens.haptics.<an>.kotlin` doğrudan kullanılabilir. 13T'de şiddet denetimi (`Vibrator.hasAmplitudeControl()`) ölçülmedi; yoksa şiddetler yok sayılır, süreler kalır.
- **Ses:** `SoundPool`, `AudioAttributes.USAGE_MEDIA`; çalınan düzey dosya × İz'in ses ayarı × telefonun medya ses düzeyi. "Dokunuş sesleri" kapalıyken `touchSound: true` olan dört ses (`tap`, `tick`, `open`, `back`) çalmaz.
- **Hareket:** Android'in "Animasyonları kaldır" ayarı açıksa hareketler kısa geçişe iner, renk ve parlaklık değişimleri kalır.
- **Sistem ekranları:** bildirim kartı, izin pencereleri, dosya seçici ve paylaşma penceresi sistemindir. Kartta İz'in denetimindekiler `design/iz2/README.md` "Sistemin çizdiği ekranlar"dadır.

## Sesler

| Dosya | An | Bayt |
|---|---|---|
| `back.ogg` | geri, kapat, geri al | 22972 |
| `delete.ogg` | kayıt silindi, basılı tutarak onaylanan silme | 43067 |
| `done.ogg` | içe aktarma bitti, dışa aktarma paylaşıldı, yeni yıldız doğdu | 71062 |
| `end.ogg` | oturum bitti | 111534 |
| `mood.ogg` | ruh hali kaydedildi | 107390 |
| `notify.ogg` | bildirim, ses ayarının deneme sesi | 67880 |
| `open.ogg` | sayfa, alt sayfa, bildirim çubuğu açılışı | 31368 |
| `reject.ogg` | uyku sürerken kilitli alan, geçersiz form | 25004 |
| `save.ogg` | kayıt eklendi ya da güncellendi, kalem eklendi, izin verildi | 47070 |
| `start.ogg` | oturum başladı | 105496 |
| `tap.ogg` | dokunuş | 21761 |
| `tick.ogg` | basılı tutma başlangıcı, renk alanında gezinme, çark, onay dolarken | 13752 |

Toplam 668 356 bayt (WAV'larda 7 079 664 bayt). 44,1 kHz, stereo.

## Yazı tipleri

| Dosya | Kalınlık | Kullanım | Lisans |
|---|---|---|---|
| `fonts/Barlow-Regular.ttf` | 400 | metin, liste satırı, giriş | SIL Open Font License 1.1 (`fonts/OFL-Barlow.txt`) |
| `fonts/Barlow-SemiBold.ttf` | 600 | düğmeler | SIL OFL 1.1 |
| `fonts/BarlowCondensed-SemiBold.ttf` | 600 | başlıklar, alan adları, büyük değerler | SIL OFL 1.1 |

Önizlemenin kendi panelinde ve sistem ekranlarının çiziminde kullanılan IBM Plex uygulamaya girmez. Barlow'un OFL'i yazı tipinin uygulamayla birlikte dağıtılmasına izin verir; yazı tipi tek başına satılamaz, değiştirilirse adı değişir. Uygulamanın "Hakkında" bölümü yazı tipini ve lisansını anar.
