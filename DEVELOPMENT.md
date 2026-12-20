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
- Oynatıcı önbelleği: yt-dlp'de kapalı olan bu ayarı `app/src/main/assets/python/doco_yt_dlp.py` açar ve her çalışmada çalıştığını kendisi dener, olmazsa yt-dlp önbelleksiz çalışır. `PlayerCache.kt` son 3 oynatıcıyı tutar; önbellekle başarısız olan isteği o kayıtları silip bir kez önbelleksiz tekrarlar.
- `data`: ayarlar (DataStore). Dil burada değil, Android'in uygulama dili ayarında durur.
- `ui`: Compose ekranları. Material kullanılmaz; bütün renkler `LocalDocoColors` üzerinden gelir, ekranlara sabit renk yazılmaz.
- `ui/Themes.kt` masaüstündeki `src/js/theme.js` dosyasının karşılığıdır. Masaüstü değişirse `scripts/theme-golden.mjs` ile beklenen değerler yenilenir ve Kotlin tarafı da güncellenir.
- Tasarım kaynağı `design-reference/README.md`. Dokunulan her öğe en az 48 dp, yazılar `sp`, metinler `values/` (İngilizce) ve `values-tr/` içinde.

## Derleme

`gradlew.bat :app:assembleDebug` (JDK 21, Android SDK yolu `local.properties` içinde).
Emülatör için `-Pemulator` eklenir (x86_64, sadece debug). Birim testleri: `gradlew.bat :app:testDebugUnitTest`.
gallery-dl derleme sırasında sabit sürüm ve SHA-256 ile PyPI'dan indirilir. Python, ffmpeg ve QuickJS `ytdlnis_packages` ile gelir.
