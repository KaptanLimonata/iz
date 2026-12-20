# Ortam

Geliştirme ortamı bir kez ölçülür ve derleme ona güvenir; bir şeyin değiştiğinden şüphelenilirse yeniden ölçülür ve satır güncellenir. Değerler geliştirmenin yapıldığı Windows bilgisayarında ölçüldü; başka bir makinede sürümler farklı olabilir.

| Ne | Değer | Ölçüm komutu |
|---|---|---|
| İşletim sistemi | Windows 11 Pro 10.0.26300.10251, amd64 | `cmd //c ver` |
| Node (kayıt hook'u) | v24.14.1 | `node --version` |
| JDK | Temurin OpenJDK 25.0.2 (tek JDK), `JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-25.0.2.10-hotspot` | `java -version` |
| Gradle | 9.5.1 (wrapper) | `grep distributionUrl android/gradle/wrapper/gradle-wrapper.properties` |
| Android SDK | `%LOCALAPPDATA%\Android\Sdk`; `ANDROID_HOME` tanımlı değil, proje `android/local.properties` ile verir | `ls` |
| SDK platformları | android-35, android-36.1, android-37.0 | `ls $SDK/platforms` |
| build-tools | 34.0.0, 36.1.0, 37.0.0 | `ls $SDK/build-tools` |
| adb | 1.0.41 (platform-tools 37.0.0) | `adb version` |
| Emülatör | 36.5.11.0; AVD `Pixel_8` (`avdmanager create avd -n Pixel_8 -k "system-images;android-35;google_apis_playstore;x86_64" -d pixel_8` ile kurulur; API 35, 1080×2400, 420 dpi, google_apis_playstore x86_64); WHPX hızlandırma çalışır | `emulator -version`, `emulator -list-avds` |
| cmdline-tools | 23.0, `cmdline-tools/latest/bin/android.exe`; paket kurma `android --no-metrics sdk install platforms/android-37.0`; `sdkmanager` bu sürümde yoktur | |
| Android Studio | kurulu değil; derleme `gradlew.bat` ile | |
| PATH'te olmayanlar | Flutter, kotlinc, gradle (Gradle yalnız wrapper ile) | `which` |
| Python | 3.14.4 | `python --version` |
| .NET SDK | 10.0.302 (köprü sunucusu `bridge/`) | `dotnet --version` |
| Rust | rustc 1.96.0 (ac68faa20 2026-05-25), cargo 1.96.0 (30a34c682 2026-05-25); `tools/catalog/` ve `tools/sound/` yerel önbellekten `--offline` derlenir; `tools/districts/` `serde_json`'u crates.io'dan alır; derleme çıktısı git dışı bir hedef dizine (`CARGO_TARGET_DIR`) yazılır | `rustc --version`, `cargo --version` |
| ffmpeg | 8.1.2-full_build-www.gyan.dev (libvorbis ile; `tools/sound/to-ogg.ps1`), winget ile kurulu | `ffmpeg -version` |
| Tailscale | 1.106.6 (commit 30c547a207dbbdf5bf197462c568a952e7c75c9a); PATH'te değil, `C:\Program Files\Tailscale\tailscale.exe` | `"/c/Program Files/Tailscale/tailscale.exe" version` |
| Git | 2.53.0.windows.2 | `git --version` |
| Erişilebilir depolar | maven.google.com, dl.google.com, repo1.maven.org, plugins.gradle.org erişilebilir | |
| Hedef cihaz | Xiaomi 13T; HyperOS 2.0, OS sürüm `2.0.213.0.VMFMIXM`; Android 15 (API 35), derleme `AP3A.240905.015.A2`. Ölçüldü (13T): Ayarlar ekranı ve USB adb ile `ro.build.version.release=15`, `ro.build.version.sdk=35`, `ro.mi.os.version.incremental=OS2.0.213.0.VMFMIXM`, `ro.build.id=AP3A.240905.015.A2`; model `2306EPN60G` | `adb -s <seri> shell getprop ro.build.version.release` (ve `ro.build.version.sdk`, `ro.mi.os.version.incremental`, `ro.build.id`); ölçüm adımı M1 (`architecture/passive-sources.md`) |
