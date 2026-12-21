**Türkçe** · [English](#english)

# Burock DoCo Android

YouTube, Instagram, Facebook, X ve TikTok'tan **video**, **ses** ve **fotoğraf** indiren uygulamanın Android sürümü.
Burası kaynak kodudur; uygulamayı indirmek için: **[BurockDoCo-Download](https://github.com/Burak819/BurockDoCo-Download)**

- Android 10 ve üstü, 64 bit (arm64) telefonlar ve tabletler. Türkçe ve İngilizce.
- Linki yapıştır ya da başka bir uygulamadan **Paylaş › Burock DoCo** ile gönder. İndirmeler ekran kapalıyken de sürer.
- Video (kalite seçimi, altyazı), ses (MP3, M4A, Opus…), fotoğraflar ve çoklu gönderiler; dosya onarma ve dönüştürme.
- Reklam yok, izleme yok, hesap açmak gerekmez. Bağladığın Instagram ve Facebook oturumları sadece telefonunda, şifreli durur.

Arayüz Kotlin ve Jetpack Compose ile yazıldı; indirmeyi yt-dlp, gallery-dl ve FFmpeg yapar.

## Derleme

Gerekenler: JDK 21 ve Android SDK (platform 37, build-tools 36). SDK'nın yeri `local.properties` içinde ya da `ANDROID_HOME` ile verilir.

```
gradlew.bat :app:testDebugUnitTest     # birim testleri
gradlew.bat :app:assembleDebug         # app/build/outputs/apk/debug/app-debug.apk
gradlew.bat :app:assembleDebug -Pemulator     # bilgisayardaki emülatör için (x86_64)
```

Derleme yt-dlp, gallery-dl ve QuickJS-ng'yi resmi adreslerinden indirir ve SHA-256 değerlerini kontrol eder.
`assembleRelease` senin bilgisayarında **imzasız** bir APK üretir. Kendi anahtarınla imzaladığın bir kopya çalışır ama
resmi sürümün üzerine kurulamaz ve kendini güncellemez. Resmi sürümün nasıl hazırlandığı: [RELEASING.md](RELEASING.md)

## Lisans

Copyright © 2026 Burak819. Kod **GNU GPL v3.0** ile lisanslıdır, metni [LICENSE](LICENSE) dosyasındadır.
Garanti verilmez. İndirdiğin içeriğin telif haklarından ve sitelerin kurallarına uymaktan sen sorumlusun.

Uygulamayla gelen programların ve kütüphanelerin kendi lisansları vardır. Listesi ve metinleri
[app/src/main/assets/licenses](app/src/main/assets/licenses) klasöründe ve uygulamanın içinde
**ayarlar › hakkında › bileşen lisansları** sayfasındadır. Başlıcaları: yt-dlp (Unlicense), gallery-dl (GPL-2.0),
FFmpeg (GPL-3.0), Python (PSF-2.0), QuickJS-ng (MIT), JetBrains Mono (OFL-1.1), AndroidX (Apache-2.0).
FFmpeg, Python ve QuickJS'in Android derlemeleri [YTDLnis packages](https://github.com/deniscerri/ytdlnis-packages) projesindendir.

---

# English

The Android version of Burock DoCo, an app that downloads **video**, **audio** and **photos** from YouTube, Instagram,
Facebook, X and TikTok. This is the source code; to download the app go to
**[BurockDoCo-Download](https://github.com/Burak819/BurockDoCo-Download/blob/main/README.en.md)**

- Phones and tablets with Android 10 or newer and a 64-bit (arm64) processor. In Turkish and English.
- Paste a link or send it from another app with **Share › Burock DoCo**. Downloads go on while the screen is off.
- Video (choice of quality, subtitles), audio (MP3, M4A, Opus…), photos and posts with several items; repairs and converts files.
- No ads, no tracking, no account needed. The Instagram and Facebook sessions you connect stay on your phone, encrypted.

The interface is written in Kotlin with Jetpack Compose; yt-dlp, gallery-dl and FFmpeg do the downloading.

## Building

You need JDK 21 and the Android SDK (platform 37, build-tools 36). `local.properties` or `ANDROID_HOME` tells where the SDK is.

```
./gradlew :app:testDebugUnitTest     # unit tests
./gradlew :app:assembleDebug         # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleDebug -Pemulator     # for the emulator on a PC (x86_64)
```

The build downloads yt-dlp, gallery-dl and QuickJS-ng from their official addresses and checks their SHA-256 values.
`assembleRelease` gives you an **unsigned** APK. A copy signed with your own key works, but it cannot be installed over
the official version and does not update itself. How the official version is made: [RELEASING.md](RELEASING.md)

## License

Copyright © 2026 Burak819. The code is licensed under the **GNU GPL v3.0**, see [LICENSE](LICENSE).
There is no warranty. You are responsible for the copyright of what you download and for following the rules of the sites.

The programs and libraries that come with the app have licenses of their own. The list and the texts are in
[app/src/main/assets/licenses](app/src/main/assets/licenses) and in the app under **settings › about › component licenses**.
The main ones: yt-dlp (Unlicense), gallery-dl (GPL-2.0), FFmpeg (GPL-3.0), Python (PSF-2.0), QuickJS-ng (MIT),
JetBrains Mono (OFL-1.1), AndroidX (Apache-2.0). The Android builds of FFmpeg, Python and QuickJS come from
[YTDLnis packages](https://github.com/deniscerri/ytdlnis-packages).
