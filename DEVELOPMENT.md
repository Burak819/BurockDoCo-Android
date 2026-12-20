# Burock DoCo Android

Burock DoCo'nun Android sürümü. Yerel Kotlin + Jetpack Compose, en düşük Android 10 (API 29), sadece arm64-v8a.

## Kurallar

- Raporlar ve kullanıcıya yazılan her şey **Türkçe** olur. Kod, dosya adları ve commit mesajları İngilizcedir.
- Kullanıcı istemeden yayın yapılmaz, release açılmaz, force-push atılmaz. Repo private kalır.
- İmza anahtarı ve şifreleri hiçbir çıktıya, loga ya da commit'e yazılmaz. Anahtar dosyaları (`*.jks`, `*.keystore`) repoya girmez.
- Oturum çerezleri düz metin olarak dışarı çıkarılmaz, diske yazılmaz ve loglanmaz. Ekrana da yazılmaz.
- Masaüstü repolarına (BurockDoCo, BurockDoCo-Download) buradan dokunulmaz.

## Paket adları

- Gerçek uygulama: `com.burock.doco`
- Debug derlemesi: `com.burock.doco.debug`, gerçek sürümle yan yana durabilir.
- Eski deneme uygulaması (`com.burock.doco.deneme`) artık kullanılmıyor.

## Yapı (`app/src/main/java/com/burock/doco/`)

- `engine`: indirme motoru (yt-dlp, gallery-dl, ffmpeg, kayıt, ön plan servisi, Instagram girişi). `ui` ya da `data` kullanmaz.
- JavaScript motoru: yt-dlp `app/src/main/js-engine/run.sh` betiğini çalıştırır. Betik QuickJS-ng'yi dener, olmazsa aynı istekte Python paketindeki eski QuickJS'e döner ve nedeni loga yazılır. QuickJS-ng'nin sürümü ve SHA-256 değerleri `app/build.gradle.kts` içinde sabittir, güncellerken lisans dosyası da kontrol edilir.
- Oynatıcı önbelleği: yt-dlp'de kapalı olan bu ayarı `app/src/main/assets/python/doco_yt_dlp.py` açar ve her çalışmada çalıştığını kendisi dener, olmazsa yt-dlp önbelleksiz çalışır. `PlayerCache.kt` son 3 oynatıcıyı tutar. Hata oynatıcıyla ilgiliyse o kayıtları silip isteği bir kez önbelleksiz tekrarlar; ağ hatasında ya da silinmiş videoda kayda dokunmaz.
- yt-dlp sürümü: derleme, günün son sürümünü pakete koyar (`FetchYtDlp`, internet yoksa eldeki kopya, 30 günden eskiyse uyarı). Uygulama ilk açılışta ve sonra haftada bir kendisi günceller (`YtDlpUpdater.kt`); olmazsa eskisiyle çalışır ve bir sonraki açılışta yine dener.
- İndirme akışı: `Extractor.kt` linki okur, `Pipeline.kt` tek işi yapar, `DownloadQueue.kt` sırayı tutar ve diske yazar, `Downloads.kt` bunları `DownloadService.kt` (ön plan servisi ve bildirim) ile birleştirir. Yarım kalan iş `.part` dosyasından sürer. Kalite listesi, biçim seçimi ve dosya adı masaüstündeki Rust koduyla aynı kurallardır (`Formats.kt`, `Post.kt`, `FileNames.kt`); masaüstü değişirse burası da değişir.
- Programların çıktısı `lines()` ile değil `outputLines()` ile bölünür: yt-dlp `ERROR:` ile mesajın arasına `\r` koyar.
- Motorun kullanıcıya görünen metinleri `Texts.kt` üzerinden `values/` ve `values-tr/` içinden gelir.
- `data`: ayarlar (DataStore). Dil burada değil, Android'in uygulama dili ayarında durur.
- `ui`: Compose ekranları. Material kullanılmaz; bütün renkler `LocalDocoColors` üzerinden gelir, ekranlara sabit renk yazılmaz.
- `ui/Themes.kt` masaüstündeki `src/js/theme.js` dosyasının karşılığıdır. Masaüstü değişirse `scripts/theme-golden.mjs` ile beklenen değerler yenilenir ve Kotlin tarafı da güncellenir.
- Tasarım kaynağı `design-reference/README.md`. Dokunulan her öğe en az 48 dp, yazılar `sp`, metinler `values/` (İngilizce) ve `values-tr/` içinde.

## Derleme

`gradlew.bat :app:assembleDebug` (JDK 21, Android SDK yolu `local.properties` içinde).
Emülatör için `-Pemulator` eklenir (x86_64, sadece debug). Birim testleri: `gradlew.bat :app:testDebugUnitTest`.
gallery-dl derleme sırasında sabit sürüm ve SHA-256 ile PyPI'dan indirilir. Python, ffmpeg ve QuickJS `ytdlnis_packages` ile gelir.
