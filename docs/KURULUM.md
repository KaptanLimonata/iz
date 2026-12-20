# İz kurulum ve kullanım rehberi

Bu rehber İz'i sıfırdan kendi telefonuna ve bilgisayarına kurmayı adım adım anlatır: uygulamayı derlemek, kendi imza
anahtarını üretmek, telefona kurmak, izinleri vermek, bilgisayardaki köprüyü (IzBridge) kurmak, Claude Code'u ve
claude.ai'yi bağlamak, telefonu Tailscale üzerinden eşitlemek. Sonda projenin nasıl geliştirildiği anlatılır.

Kısaltmalar:
- **Köprü (IzBridge):** bilgisayarda çalışan küçük sunucu. Claude'un İz'in verisini okumasını ve yazmasını sağlar.
- **MCP:** Model Context Protocol. Claude'un dış araçları çağırma biçimi.
- **Tailnet:** Tailscale'in senin cihazların arasında kurduğu özel ağ.
- **adb:** Android Debug Bridge. Bilgisayarın USB üzerinden telefona komut göndermesini sağlayan araç.

## İçindekiler

1. [Ne kuruluyor](#1-ne-kuruluyor)
2. [Gerekenler](#2-gerekenler)
3. [Uygulamayı derlemek](#3-uygulamayı-derlemek)
4. [İmza anahtarı](#4-imza-anahtarı)
5. [Telefona kurmak ve izinler](#5-telefona-kurmak-ve-izinler)
6. [Örnek veriyle denemek](#6-örnek-veriyle-denemek)
7. [Köprüyü kurmak ve Claude Code'a bağlamak](#7-köprüyü-kurmak-ve-claude-codea-bağlamak)
8. [Telefonu Tailscale üzerinden eşitlemek](#8-telefonu-tailscale-üzerinden-eşitlemek)
9. [claude.ai bağlantısı (uzaktan erişim)](#9-claudeai-bağlantısı-uzaktan-erişim)
10. [Güvenlik notları](#10-güvenlik-notları)
11. [Testler](#11-testler)
12. [Sorun giderme](#12-sorun-giderme)
13. [Nasıl geliştirildi](#nasıl-geliştirildi)

## 1. Ne kuruluyor

| Parça | Nerede | Görevi |
|---|---|---|
| İz (Android uygulaması) | Telefon | Kayıtların asıl yeri (Room veritabanı). Elle kayıt, pasif toplama, gök ekranı, Durum, ilişkiler, yedek. |
| IzBridge | Windows bilgisayar | MCP sunucusu. Claude'un araçları, şifreli kopya, yazma kuyruğu, işlem yedekleri ve geri alma. |
| Tailscale (isteğe bağlı) | Telefon ve bilgisayar | Telefon USB'de değilken eşitleme (Serve) ve claude.ai'nin köprüye ulaşması (Funnel). |
| Claude Code ve/veya claude.ai | Bilgisayar / web | İz'in verisini köprünün araçlarıyla okur ve yazar. |

Yalnız uygulamayı kurup köprüsüz de kullanabilirsin. Köprü, Claude'un verine erişmesi için gerekir.

## 2. Gerekenler

- **Bilgisayar:** Windows 10 ya da 11. Köprü Windows'a özgü parçalar kullanıyor: verileri Windows'un şifreleme
  servisi DPAPI ile saklıyor, Görev Zamanlayıcı ile başlıyor ve PowerShell betikleriyle kuruluyor.
- **JDK 17 ya da üstü:** proje JDK 25 ile geliştirildi. `java -version` ile kontrol et.
- **Android SDK:** platform `android-37`, build-tools ve platform-tools (`adb`). Android Studio gerekmez. SDK'yı
  Android Studio ile ya da komut satırı araçlarıyla (cmdline-tools) kurabilirsin.
- **.NET 10 SDK:** köprü için gerekli. `dotnet --version` ile kontrol et.
- **Telefon:** Android 8.0 (API 26) ya da üstü. Proje Xiaomi 13T (HyperOS 2, Android 15) üzerinde ölçüldü.
- **İsteğe bağlı:**
  - Tailscale (telefonda ve bilgisayarda).
  - Claude Code ya da claude.ai hesabı.
  - Akıllı saat ve Health Connect: adım ve saat uykusu için. Proje Mi Fitness'ın Health Connect'e yazdığı veriyle
    denendi.
- **Yalnız araçları yeniden üretmek istersen:** Rust (`tools/catalog`, `tools/districts`, `tools/sound`), Python 3
  ve ffmpeg.

Sürümlerin tam listesi: [`architecture/platform.md`](../architecture/platform.md).

## 3. Uygulamayı derlemek

1. Depoyu indir:
   ```powershell
   git clone https://github.com/KaptanLimonata/iz.git
   cd iz
   ```
2. `android\local.properties` dosyasını oluştur. Bu dosya SDK'nın yerini gösterir ve git'e girmez:
   ```properties
   sdk.dir=C\:\\Users\\<kullanıcı-adın>\\AppData\\Local\\Android\\Sdk
   ```
3. Birim testlerini koş, sonra APK'yı derle:
   ```powershell
   cd android
   .\gradlew.bat :app:testDebugUnitTest
   .\gradlew.bat :app:assembleRelease
   ```
   APK şu yolda oluşur: `android\app\build\outputs\apk\release\app-release.apk`.

İlk derleme bağımlılıkları indirir ve birkaç dakika sürebilir. Bağımlılıklar maven.google.com, repo1.maven.org ve
plugins.gradle.org'dan gelir.

## 4. İmza anahtarı

Android, bir uygulamanın güncellemesini yalnız aynı anahtarla imzalanmışsa kabul eder. Kendi anahtarını bir kez üret
ve sakla. Anahtarı kaybedersen telefondaki İz'i güncelleyemezsin: uygulamayı silip yeniden kurman gerekir, bu da
telefondaki verinin silinmesi demektir.

`keystore\` klasörü git'in dışındadır (`.gitignore`). Oluşturmak için:

```powershell
mkdir ..\keystore
keytool -genkeypair -v -keystore ..\keystore\iz-release.jks -alias iz -keyalg RSA -keysize 4096 -validity 10000
```

`keytool` JDK ile birlikte gelir. Komut senden bir şifre ve isim bilgileri ister. Sonra `keystore\keystore.properties`
dosyasını yaz:

```properties
storeFile=iz-release.jks
storePassword=<şifre>
keyAlias=iz
keyPassword=<şifre>
```

Bu dosya varsa `assembleRelease` APK'yı senin anahtarınla imzalar. Yoksa Android'in hata ayıklama anahtarını kullanır;
bu anahtar yalnız denemek içindir. `keystore\` klasörünü yedekle, ama hiçbir yere yükleme.

**Paket adı:** Uygulamanın kimliği `io.github.kaptanlimonata.iz`. Kendi sürümünü dağıtacaksan
`android/app/build.gradle.kts` içindeki `applicationId`'yi kendi adınla değiştirmen iyi olur. Manifest'teki içerik
sağlayıcı adresi `applicationId`'den türer; köprü tarafında `bridge/IzBridge/Phone/ProviderContract.cs` içindeki
`Authority` sabitini aynı ada (`<applicationId>.bridge`) çevirmen gerekir. Koddaki Kotlin paket adını değiştirmen
gerekmez.

## 5. Telefona kurmak ve izinler

1. Telefonda **Geliştirici seçenekleri**ni aç (Ayarlar › Telefon hakkında › Sürüm numarasına 7 kez dokun) ve
   **USB hata ayıklama**yı aç. Xiaomi'de ayrıca **USB ile yükle** ve **USB hata ayıklama (Güvenlik ayarları)** da açık
   olmalı.
2. Telefonu USB ile bağla. Telefonda çıkan "USB hata ayıklamaya izin ver" sorusunu kabul et. Sonra bilgisayarda:
   ```powershell
   adb devices
   adb install -r app\build\outputs\apk\release\app-release.apk
   ```
   `-r` önceki kurulumun üstüne kurar ve veriyi korur. Bu ancak aynı anahtarla imzalanmış APK'da çalışır.
3. **APK'yı dosya ya da mesajla aktarıyorsan:** Play Protect kurulumu engelleyebilir. Android'in "kısıtlı ayarlar"
   kuralı da bu yolla kurulan uygulamalarda bildirim erişimini ve kullanım erişimini kilitleyebilir. Uygulama bilgisi ›
   ⋮ › "Kısıtlı ayarlara izin ver" ile açılır. USB ile `adb install` bu engellere takılmaz.
4. İz'i aç. İzinler ilk ihtiyaçta, nedeni yazılarak istenir. Hepsi isteğe bağlıdır. Vermediğin izinle ilgili alan
   boş kalır, uygulama yine çalışır.

| İzin | Ne için |
|---|---|
| Bildirim | Oturum kartı, ruh hali ritmi hatırlatmaları |
| Tam zamanlı alarm | Günde dört ruh hali hatırlatması (Android 12+) |
| Fiziksel etkinlik | Uyku sırasında gece hareketi |
| Kullanım verisi erişimi (özel erişim) | Toplam ekran süresi ve ekranın açılma sayısı. Uygulama adları saklanmaz. |
| Bildirim erişimi (özel erişim) | Günlük bildirim sayısı. Metinler okunmaz, yalnız sayı saklanır. |
| Health Connect: adım, uyku | Saatin ya da telefonun Health Connect'e yazdığı adım ve uyku kayıtları |

Alanlar ve kurallar: [`architecture/tracking.md`](../architecture/tracking.md). Pasif kaynakların pil ve gizlilik
ölçümleri: [`architecture/passive-sources.md`](../architecture/passive-sources.md).

## 6. Örnek veriyle denemek

`example\` klasöründe uydurma veri var:
- `sleep.txt`: uyku günlüğü metni. Her gün için tarih, "Kalkma: hh.mm", "Yatma: hh.mm" satırları.
- `location.txt`: il ve ilçe kalışları.

İki yol var:
- **Uygulamadan:** Ayarlar › İçe aktar. Dosyayı seç, önizlemeye bak, onayla.
- **Hata ayıklama derlemesinde, otomatik:** dosyaları uygulamanın `import` klasörüne koy. İz açılınca içe aktarır ve
  dosyaları siler.
  ```powershell
  cd android; .\gradlew.bat :app:installDebug
  adb push ..\example\sleep.txt /sdcard/Android/data/io.github.kaptanlimonata.iz.debug/files/import/sleep.txt
  adb push ..\example\location.txt /sdcard/Android/data/io.github.kaptanlimonata.iz.debug/files/import/location.txt
  ```

Konum için Google Haritalar Zaman Çizelgesi'nin dışa aktarılmış dosyası da okunur: gökte Konum yıldızı › "Zaman
Çizelgesi'ni içe aktar". Dışa aktarma telefonda Google'ın kendi ayarlarından yapılır; menü yolu Android sürümüne göre
değişir. İz yalnız il, ilçe ve süreyi saklar; koordinat saklamaz.

## 7. Köprüyü kurmak ve Claude Code'a bağlamak

1. Köprünün testlerini koş:
   ```powershell
   cd bridge
   dotnet test IzBridge.Tests
   ```
2. Köprü USB üzerinden tek bir telefonla konuşur ve onu seri numarasıyla tanır. `adb devices`'ın gösterdiği seriyi
   bir kez ayarla, sonra **yeni bir terminal** aç:
   ```powershell
   setx IZ_PHONE_SERIAL <seri>
   ```
3. Kurulumu **kendi PowerShell terminalinde** çalıştır, bir uygulamanın kum havuzunun içinden değil:
   ```powershell
   powershell -ExecutionPolicy Bypass -File bridge\install.ps1
   ```
   Betik sırasıyla şunları yapar:
   - Köprüyü `%LOCALAPPDATA%\IzBridge\bin`'e yayımlar.
   - Oturum açılışında başlayan `IzBridge` görevini kurar. Görev sınırlı yetkiyle çalışır.
   - Sunucuyu bir kez başlatır.
   - Claude Code'a `iz` adıyla kaydeder: `claude mcp add --transport http --scope user iz http://127.0.0.1:47801/mcp`.
     Anahtar yalnız bellekte tutulur, ekrana ve dosyaya yazılmaz.
   - Sunucunun yalnız `127.0.0.1` üzerinde dinlediğini denetler.
4. Claude Code'da dene: *"İz'de bugün neler var?"* ya da *"Son bir haftanın uykusunu özetle."* Claude
   `list_trackers`, `get_day`, `get_records`, `get_status` gibi araçları kullanır.

Kaldırmak için `powershell -ExecutionPolicy Bypass -File bridge\uninstall.ps1` çalıştır. Görev, Claude Code kaydı ve
program silinir. `%LOCALAPPDATA%\IzBridge` altındaki yedekler ve kopya durur.

**Claude neler yapabilir:** okuma, ekleme, düzeltme, silme ve geri alma. Her yazmadan önce işlem yedeği alınır;
`undo_operation` ya da `IzBridge.exe undo <istek-kimliği>` geri alır. Claude'un eklediği kayıt uygulamada küçük
şeftali renkli bir kıvılcımla görünür. Ruh hali kaydı Claude'un araçlarında yoktur, onu yalnız sen seçersin. Araçların
tam listesi: [`architecture/claude-bridge.md`](../architecture/claude-bridge.md) bölüm 4.

## 8. Telefonu Tailscale üzerinden eşitlemek

Telefon USB'de değilken de Claude'un güncel veriyi görmesi için İz, bilgisayara tailnet üzerinden eşitleme turları
gönderir. Tur kısa bir istektir; gönderildiği anlar ve pil kuralları `claude-bridge.md` bölüm 7'de yazılı.

1. Tailscale'i bilgisayara ve telefona kur, ikisinde de **aynı hesapla** giriş yap. Tailscale yönetim panelinde
   **MagicDNS** ve **HTTPS sertifikaları** açık olmalı.
2. Telefon USB'ye takılıyken eşleştir:
   ```powershell
   & "$env:LOCALAPPDATA\IzBridge\bin\IzBridge.exe" phone pair
   ```
   Komut Tailscale Serve'ü açar: tailnet içinden `https://<bilgisayar>.<tailnet>.ts.net:8443` adresi telefon
   girişine (`127.0.0.1:47803`) gider. Sonra yeni bir telefon anahtarı üretir ve onu İz'e USB üzerinden yazar.
   Anahtar ağdan geçmez.
3. İz'de Ayarlar › **Bilgisayarla eşitleme** satırında "Eşleşti" ve son eşitlemenin saati görünür.

Kapatmak için `IzBridge.exe phone off` çalıştır. Serve kapanır ve telefon girişi her isteği reddeder.

## 9. claude.ai bağlantısı (uzaktan erişim)

claude.ai (web ya da telefon uygulaması) bilgisayarındaki köprüye Tailscale Funnel üzerinden ulaşır. Funnel bu tek
girişi internete açar. Giriş iki kuralla korunur:
- İstek, adresin içindeki rastgele anahtarı taşımalı.
- İstek, Anthropic'in yayımladığı çıkış adres aralıklarından gelmeli: `bridge/IzBridge/duet.json`, kaynağı
  https://platform.claude.com/docs/en/api/ip-addresses .

1. Bilgisayarda bir kez:
   ```powershell
   & "$env:LOCALAPPDATA\IzBridge\bin\IzBridge.exe" setup
   ```
   Komut Tailscale'in kurulu ve girişli olduğunu denetler, Funnel'ı (443) Duet girişine (`127.0.0.1:47802`) yönlendirir
   ve bağlantı adresini ekrana yazar: `https://<bilgisayar>.<tailnet>.ts.net/mcp/<anahtar>`. Adres hiçbir dosyaya ya da
   günlüğe yazılmaz.
2. claude.ai'de ayarlardaki bağlayıcılar bölümünden özel bir bağlayıcı ekle ve adres olarak bu adresi gir. Menü
   adları claude.ai'nin sürümüne göre değişebilir; bu rehberde doğrulanmadı.
3. Bağlantıyı **İz'den de açıp kapatabilirsin:** Ayarlar › **Claude bağlantısı** › "Bağlantıyı aç" / "Bağlantıyı
   kapat". İz isteği bir sonraki eşitleme turunda köprüye iletir. Sayfa bağlantının durumunu ve Claude'un son erişim
   anını gösterir. Adres de buradan kopyalanabilir.

Bağlantıyı kapatmak için `IzBridge.exe duet off` çalıştır. Anahtarı değiştirmek için `IzBridge.exe duet rotate-key`
çalıştır: eski adres hemen geçersiz olur ve yeni adres ekrana yazılır.

## 10. Güvenlik notları

- **Anahtarlar senin makinende üretilir.** Köprünün anahtarları ilk çalıştırmada rastgele üretilir ve DPAPI ile
  şifrelenip `%LOCALAPPDATA%\IzBridge`'de saklanır. Telefonun eşitleme anahtarı Android Keystore'daki bir anahtarla
  şifrelenir. Bu depoda hiçbir gizli değer yoktur.
- **claude.ai bağlantı adresi bir parola gibidir.** Adresi ele geçiren biri, Anthropic'in sunucuları üzerinden kendi
  claude.ai hesabına ekleyip İz'in verisini okuyabilir ve yazabilir. Adresi kimseyle paylaşma, ekran görüntüsünde
  gösterme. Sızdığını düşünürsen anahtarı değiştir (`duet rotate-key`).
- **Kullanmadığında kapat.** Funnel ile açılan adresler için Tailscale'in aldığı TLS sertifikaları herkese açık
  sertifika kayıtlarında görünür, bu yüzden bilgisayarının adı bulunabilir. Anahtar ve IP süzgeci yine korur, ama en
  güvenlisi bağlantıyı yalnız kullanırken açık tutmaktır.
- **Yerel girişler yalnız `127.0.0.1`'de dinler.** Yerel ağdaki başka bir cihaz bu girişlere ulaşamaz.
- **APK taraması.** `python tools/apk_scan.py <apk>` sürüm APK'sının izinlerini, bağımlılıklarını ve ağ hedeflerini
  beklenen listelerle (`tools/apk_expect/`) karşılaştırır. Uygulamaya yeni bir ağ hedefi ya da veri gönderen bir
  kütüphane eklenmişse tarama düşer.

## 11. Testler

```powershell
cd android
.\gradlew.bat :app:testDebugUnitTest            # JVM birim testleri
.\gradlew.bat :app:connectedDebugAndroidTest    # cihaz/emülatör testleri
cd ..\bridge
dotnet test IzBridge.Tests                      # köprü testleri
```

Cihaz testleri bağlı **her** cihaza kurulur. Testi yalnız emülatörde koşmak için önce `$env:ANDROID_SERIAL =
"emulator-5554"` ayarla. Testler Pixel 8, API 35 emülatöründe koşuldu (`architecture/platform.md`).

## 12. Sorun giderme

- **`INSTALL_FAILED_UPDATE_INCOMPATIBLE`:** telefondaki İz başka bir anahtarla imzalanmış. Aynı anahtarla imzala ya da
  önce verini dışa aktar, uygulamayı kaldır ve yeniden kur.
- **`INSTALL_FAILED_VERSION_DOWNGRADE`:** kurduğun APK'nın `versionCode`'u telefondakinden küçük.
- **Köprü telefonu görmüyor:** `IZ_PHONE_SERIAL`'ı ayarladıktan sonra yeni bir terminal açtın mı? `adb devices`
  telefonu `device` olarak gösteriyor mu? Kayıtlar `%LOCALAPPDATA%\IzBridge\log.txt`'de.
- **Eşitleme "bilgisayara ulaşamadı" diyor:** telefonda Tailscale açık mı, iki cihaz aynı tailnet'te mi? `tailscale
  serve status` bilgisayarda 8443'ü gösteriyor mu?
- **claude.ai bağlanamıyor:** `tailscale funnel status` 443'ü gösteriyor mu? İz'de Claude bağlantısı açık mı?
  `%LOCALAPPDATA%\IzBridge\access.log` reddedilen istekleri gösterir. Kayıtta anahtar ve içerik bulunmaz.
- Derleme ve emülatörle ilgili bilinen tuzaklar: [`architecture/pitfalls.md`](../architecture/pitfalls.md).

## Nasıl geliştirildi

İz'in amacı, Claude'un okuyup takip edebildiği, verisi yalnız kullanıcıda kalan bir Android yaşam takip uygulamasıydı.
Kodun tamamı, tek bir kişinin yönlendirmesiyle birlikte çalışan birkaç **Claude Code** oturumu tarafından yazıldı.
Kullanılan yöntem kendi projende de işe yarayabilir:

- **Roller.**
  - **Lead:** iş listesini tutar, işleri dağıtır, her işi kendi koşusuyla doğrular ve commit'i yalnız o atar.
  - **İki developer:** kod yazar.
  - **Architect:** kuralları ve mimariyi `architecture/` belgelerine yazar.
  - **Designer:** arayüzü, sesi ve titreşimi tasarlar; tıklanabilir HTML önizlemeler hazırlar (`design/iz2`).
  - **Companion oturumu:** kişiyle konuşur ve onun kararlarını aynen kaydeder.

  Her dosyanın tek bir sahibi vardır. Bu yüzden iki oturum aynı dosyaya yazmaz.
- **Tek iş listesi.** Açık işler tek bir panoda durur. Her madde şu alanları taşır:
  - yazılacak yollar
  - okunacaklar
  - numaralı iş adımları
  - ölçülebilir "bitti" ölçütleri
  - kanıt
  - tıkanan noktalar

  Oturumlar birbirine kısa mesajlar gönderir (`ata`, `bitti`, `tıkandı`); işin içeriği diskteki maddede durur.
- **Önce düşen test.** Davranış ekleyen her değişiklik şu sırayla yapıldı:
  1. Test yazılır.
  2. Testin davranış eksik olduğu için düştüğü görülür.
  3. En küçük kod yazılır.
  4. Testin geçtiği görülür.

  Kırmızı ve yeşil çıktılar maddenin kanıtına girdi.
- **"Bitti"yi lead doğrular.** Bir oturumun "bitti" demesi kanıt sayılmadı. Lead her ölçütü kendi koşusuyla yeniden
  doğruladı: birim testleri, emülatör testleri, köprü testleri, APK taraması. Doğrulanan her madde ayrı bir commit
  oldu.
- **Cihaz iddiaları ölçülür.** Bir sensörün olup olmadığı, bir API'nin nasıl davrandığı ya da pil tüketimi belgeden
  alınmadı; emülatörde ya da gerçek telefonda ölçüldü (`architecture/passive-sources.md`).
- **Kararlar tek yerde.** Her kural `architecture/` belgelerinde bir kez yazılır, kod oraya atıf yapar. Kararla
  belirlenen sayılar koda gömülmez, `android/app/src/main/assets/tracking.json` içinde durur; kod onları okur ve
  aralığını denetler.
- **Gizlilik sınırı her sürümde sınanır.** Uygulamanın tek ağ hedefi kullanıcının bilgisayarıdır. Her sürüm APK'sı
  `tools/apk_scan.py` ile taranır.
- **Veri korunur.** Şema değişikliği yalnız migrasyonla yapılır, yıkıcı migrasyon yoktur. Her sürüm önceki sürümün
  üstüne emülatörde kurulur ve verinin korunduğu gösterilir.

Bu açık depo, özel geliştirme deposunun kişisel veriden arındırılmış bir kopyasıdır. Geliştirme kayıtları, kişisel
veriler ve imza anahtarı buraya alınmadı. Geçmiş burada tek bir başlangıç commit'iyle başlar.
