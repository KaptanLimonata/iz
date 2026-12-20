# Bileşenler

Ölçüler dp, yazılar sp; renk, yazı, köşe, ışıma ve hareket adları `tokens.json`'dadır (örnek: `color.panel`, `typography.rowTitle`, `motion.sheet`). Önizlemedeki karşılığı `constellation/style.css` ve `constellation/app.js`'tedir.

## Yıldız (gök)

- **Dokunma alanı:** 76 × 76 (`touch.star`), merkez yıldızın yeri (`fields.*.xDp`, `yDp`; yeni alanlarda `placement` kuralı).
- **Çekirdek:** çap `fields.*.coreDp` (uyku 15, ruh hali 12, öteki oturumlar 8-9, pasif 5, kendi alanların 7), alanın rengi (`fields.*.color`). Işıma `glow.star`: iç halka yarıçap 1,4 × s, yayılım 0,45 × s, `fields.*.glow`; dış halka 5 × s, yayılım 1,2 × s, aynı rengin 0,16 saydamlığı. Compose: iki `Brush.radialGradient` dairesi.
- **Etiket:** çekirdeğin 56 altında ortalı; ad `typography.starName`, değer `typography.starValue` (`color.textDim`). Uyku yıldızında iki değer satırı: "yatakta 8 sa 14 dk" ve "uyku 7 sa 31 dk" ya da "uyku: saat verisi yok". Pasif yıldızda etiket 50 altında, ad 12,5, değer 13.
- **Ruh hali yıldızı:** renk günün son ruh hali rengi (palet C, `moodPalette`); ölçüm yoksa içi boş 1,4 dp halka. Etiketin altında, merkezin 90 altında, dört nokta: 6 × 6, aralık 5; dolu nokta o ölçümün rengi, boş nokta 1 dp halka `rgba(236,235,245,.3)`.
- **Hâller:**
  - **Durgun:** yukarıdaki gibi.
  - **Toplanıyor:** basılı tutulurken çekirdek 1,35 × s'ye büyür ve 10 toz zerresi (3 × 3) 60 dp'den merkeze döner (`motion.gather`, 700 ms; `holdToAct`).
  - **Süren oturum:** çekirdek 1,5 × s, ışıma `glow.starRunning`; artı biçimli dört ışık çizgisi (92 × 1,2; çapraz olanlar 0,45 ölçekli) 24 sn'de bir döner (`motion.runningSpikes`); değer satırı alanın renginde "Yatıyorsun · 23:38'den beri".
  - **Kilitli:** uyku sürerken öteki alanlar; saydamlık 0,22, doygunluk 0,3.
  - **Dalga:** kayıt eklenince çekirdekten 7 kat büyüyüp sönen halka (`motion.ripple`).
  - **Doğuş:** yeni alanda (`motion.starBorn`).
  - **Boş "Yeni alan":** 16 dp kesik çizgili halka, ad `color.textFaint`.
- **Bağ çizgisi:** 1 dp, `rgba(200,195,255,.13)`; iki ucun bugün kaydı varsa `rgba(210,205,255,.36)`; uyku sürerken `.05`. Dokunma alanı 18 dp kalınlığında görünmez çizgi; hiçbir yıldız kendisine bağlı olmayan bir çizgiye 40 dp'den yakın olmaz (`placement.linkGapDp`).

## Sayfa başlığı

- Yükseklik en az 92 (üstte durum çubuğu için 40 dolgu, `spacing.headerPadding`); geri oku 44 × 44 (`touch.iconButton`), başlık `typography.pageTitle`, altında alt yazı 12 sp `color.textDim`; sağda en çok iki simge düğmesi.
- Zemin: `color.pageBackground` ve üstünde göğün karartılmış bitmap'i (`color.pageSkyDim`, saydamlık 0,55).

## Kart

- Zemin `color.panel`, köşe `radius.card` (18), iç dolgu `spacing.cardPadding` (14), kenar 1 dp iç çizgi `color.hairline`. Gölge yok.
- İstatistik kutusu (`kv`): üçlü ızgara, aralık 8, köşe 14, değer `typography.statValue`, etiket 11,5 sp.

## Alt sayfa

- Kenarlardan 8 içeride, altta 8 boşluk; köşe 28 (`radius.sheet`); zemin `color.sheetBackground`, üst kenarda 1 dp `rgba(220,215,255,.14)` çizgi ve yukarı doğru 60 dp koyu gölge; dolgu `spacing.sheetPadding`; üstte 36 × 4 tutamak.
- Arkada `color.scrim` örtü; örtüye dokunmak kapatır. Arka plan bulanıklığı yok.
- Giriş ve çıkış `motion.sheet` (alttan kayma, 420 ms).

## Liste satırı (kayıt)

- Yükseklik en az 52 (`touch.row`), dolgu `spacing.rowPadding`, altta 1 dp `color.hairline`.
- Solda 18 × 18 alan işareti: 8 dp yıldız (alanın rengi ve ışıması); yarım oturumda kesik çizgili boş halka; ruh halinde 22 × 14 renk kutusu (köşe 6).
- Ortada başlık `typography.rowTitle` (eşit genişlikli rakam) ve alt yazı `typography.rowMeta` (`color.textDim`, tek satır, sığmazsa üç nokta): ekleyen, not, "içe aktarıldı", "düzeltildi · kaynak …" (`color.accent`).
- Sağda süre ya da değer, 15 sp Barlow Condensed SemiBold. Uyku satırında sağdaki süre yatakta süredir ("6 sa 26 dk" ve 11 sp "yatakta"); alt yazıda "uyku 5 sa 49 dk" (saat), "uyku: saat verisi yok", "telafi uykusu" ya da "şekerleme".

## Uyku ışınları (gece grafiği)

- Dikey eksen 20:00'den ertesi 12:00'ye (16 saat, 186 dp); yatay eksende gece başına bir ışın, genişliği sütunun 0,55'i (2-6 dp).
- Yatakta: yatıştan kalkışa soluk ışın, dolgu `rgba(212,206,255,.16)`, 0,6 dp kenar `rgba(212,206,255,.3)`.
- Uyku (saat): saatin uyku kaydının başından sonuna, aynı ışının içinde parlak gradyan (`#d4ceff` 0,25 → 0,95 saydamlık). Saat verisi yoksa yalnız soluk ışın.
- Kalkış: ışının altında 3 dp beyaz nokta, `#d4ceff` ışımalı.
- Telafi uykusu: ışının 7 dp üstünde 2,6 dp `color.warnText` nokta; ortalamalara girmez.
- Yarım oturum: yatıştan 50 dp aşağı kesik çizgi `color.warnText`, altında "?".
- 45 günden uzun aralıkta hafta başına bir ışın (telafi uykuları dışarıda, yatakta ve uyku ayrı ortalanır).
- Gün başlığı `typography.dayHeader`, üstte 16 boşluk.

## Bağ ekranının parçaları

- **Gece ışını:** satırda 92-112 dp, 6 dp yüksek; 10 saat ışını doldurur, uzunu kesilir. Soluk baş (`rgba(212,206,255,.22)`) yatıştan uykuya dalışa, parlak gövde (`#d4ceff`'e geçiş, 6 dp parıltı) saatin uykusu. Saat kaydı yoksa yatakta süre kadar 1 dp kesikli çerçeve. Telafi uykusu: ışının ucunda 6 dp turuncu nokta (`#ffb067`).
- **Gece hareketi çentikleri:** ışının üstünde 1,5 × 5 dp çizgiler, olay başına bir, en çok 12.
- **Ruh hali noktası:** 7-16 dp daire, rengin 8 dp parıltısı; ölçüm yoksa 1 dp kesikli halka. Sayı ya da yazı taşımaz.
- **Grup küresi:** 58 dp daire, ortalama rengin 30 dp parıltısı; grubun gecesi 3'ten azsa (örnek) kesikli boş halka ve "az sabah".
- **Çubuklar:** 5 dp yüksek: adım `#e2f5d8`, uykuya dalma `#8f84ff`, ekranda geçen süre `#dcd8f5` (saydamlık 0,7); yanında değer 12 sp `color.textDim`.
- **Boş kart:** kartın içinde tek cümle ve gerekiyorsa bir düğme ("İzni aç", "Erişimi aç", "Zaman Çizelgesi'ni içe aktar").
- **Sıralama:** bölüm başlığının sağında iki küçük seçim (40 dp yüksek).

## Eşitleme çifti

- Kartın üstünde 280 × 74 dp kutu: solda telefon, sağda bilgisayar yıldızı (7 dp yarıçap, rengin 5 dp parıltısı), altlarında 11 sp `color.textDim` adları; aralarında 156 dp, 1,6 dp çizgi.
- Durum rengi ve çizgi: eşitlendi `#c4ffe2` düz; ilk tur bekleniyor `rgba(236,235,245,.6)` noktalı (2 dolu, 7 boş); ulaşılamıyor, gecikti ve köprü hatası `#ffd9a8` kesikli (10, 9; saydamlık 0,55); anahtar geçmiyor `#ffb4bd` ortası kopuk (54, 48; saydamlık 0,5); eşleşmedi çizgi yok, bilgisayar 1,2 dp boş halka.
- Altında durumun adı 18 sp Barlow Condensed 600 ve cümlesi 12,5 sp `color.textDim`, ortalı.
- Ayarlar satırında aynı renk, satırın solundaki noktadır; başlıkta zaman normal ağırlıkta (`rgba(244,242,255,.82)`), alt satırda kısa cümle.

## Kıvılcım (Claude)

- 10 × 10 dört köşeli yıldız, renk `color.claude`. Yol: `M5 0C5.5 3.3 6.7 4.5 10 5C6.7 5.5 5.5 6.7 5 10C4.5 6.7 3.3 5.5 0 5C3.3 4.5 4.5 3.3 5 0Z` (10 birimlik kutu).
- Satırda sözcüksüz durur; erişilebilirlik etiketi "Claude ekledi" ya da "Claude düzeltti". Süzgeç düğmesinde 12 × 12; seçiliyken `color.ink`.

## Aralık seçici

- Grafik başlığının altında yatay kaydırılan çip sırası: "14 gün", "30 gün", "Hepsi", "Aralık seç" (seçiliyse "4 Ara – 17 Ara").
- Çip: yükseklik en az 42, köşe 18, yazı 13,5 sp `color.textDim`, 1 dp iç çizgi; seçili çip zemin `color.accent`, yazı `color.ink`.
- "Aralık seç" alt sayfası: iki tarih satırı (başlangıç, bitiş; en az 48 yükseklik, köşe 16); satıra dokununca gün çarkı açılır (150 yükseklik, satır 40, ortadaki seçim bandı `rgba(207,200,255,.08)` ve 1 dp çizgi; kaydırma satıra oturur). Başlangıç bitişten sonraysa uyarı ve "Göster" ret verir.
- 45 günden uzun aralık haftalık çizilir ("haftalık" etiketi).

## Durum ışığı

- Satırda 18 × 18, gün şeridinde 11 × 11, anahtarda 12 × 12.
- Hâle göre renk, saydamlık ve ışıma `durum.*`: `alpha = 0,4 + 0,6 × parlaklık`, ışıma yarıçapı `6 + 22 × parlaklık`, yayılımı `1 + 8 × parlaklık`, ışıma rengi aynı rengin `0,2 + 0,45 × parlaklık` saydamlığı.
- "Öğreniyor" 1,4 dp kesik halka, "veri yok" 1,4 dp düz soluk halka.
- Satırda ışığın yanında boyutun adı (`typography.dimensionName`), hâlin adı ve yön oku (▲ ▼, 12 sp `color.accent`), altında neden cümlesi 13 sp `color.textDim`.

## Düğmeler

- **Asıl eylem hapı:** yükseklik en az 44, köşe 18, yazı `typography.pill`. Asıl olanın zemini alanın rengi, yazısı `color.ink`, ışıması `glow.mainPill`; ötekiler `color.panelRaised` ve 1 dp iç çizgi.
- **Geniş düğme:** yükseklik en az 48, köşe 18, yazı `typography.actionButton`.
  - Asıl: zemin alanın rengi, ışıma `glow.mainAction`.
  - Hayalet: saydam, 1 dp `rgba(220,215,255,.2)`.
  - Tehlikeli: yazı `color.danger`, 1 dp `rgba(255,160,170,.3)`.
- **Basılı tutarak onay:** tehlikeli düğme; basılı tutulurken soldan sağa `rgba(255,160,170,.25)` dolgu `motion.holdConfirm` sürede dolar, 350 ms'de bir tıkırtı sesi çalar. Bırakılırsa hiçbir şey olmaz; dolunca sil sesi ve titreşimi.
- **Hazır değer düğmeleri** (su 200/330/500, puan 1-5, birim): eşit genişlik, en az 48, köşe 16, Barlow Condensed SemiBold 17; seçili olan alanın renginde.
- **Artı-eksi:** 48 × 48 yuvarlak düğmeler, aradaki değer Barlow Condensed SemiBold 34.
- **Anahtar:** 46 × 26, düğmesi 20; açıkken zemin `rgba(207,200,255,.3)`, düğme beyaz ve ışımalı (`motion.switch`).

## Fısıltı (kısa bildirim)

- Altta, kenarlardan 16, alttan 54; zemin `#15122A`, köşe 20, dolgu 10 × 16, yazı 13 sp.
- "geri al" bağlantısı `color.accent`, dokunma alanı en az 40 yükseklik.
- 2,4-4 sn görünür (`motion.whisper`).

## Ruh hali alanı

- Tam ekran: palet C alanı küçük bir bitmap'ten büyütülerek yumuşatılır (bulanıklık hesabı yok). Üstte toz bulutu ve yıldızlar, kenarlarda karartma.
- Dokunulabilir bant x 8-399, y 130-800; bant palet C'nin bütün karesini taşır. Bandın kenarlarında dört sözcük, Barlow Condensed SemiBold 12, `rgba(5,4,10,.55)`.
- Seçilen nokta 22 dp beyaz çekirdekli, rengin halkalı ve 150 dp ışımalı yıldızdır.
- Kaydet çubuğu alttan 44 yukarıda (not girişi ve "Kaydet").
