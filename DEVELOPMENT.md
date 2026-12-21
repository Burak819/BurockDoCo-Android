# Burock DoCo Android

Burock DoCo'nun Android sürümü. Yerel Kotlin + Jetpack Compose, en düşük Android 10 (API 29), sadece arm64-v8a.

## Kurallar

- Raporlar ve kullanıcıya yazılan her şey **Türkçe** olur. Kod, dosya adları ve commit mesajları İngilizcedir.
- Kullanıcı istemeden yayın yapılmaz, release açılmaz, force-push atılmaz. Repo herkese açık olacak şekilde hazırlanır: kişisel bilgi, gerçek gönderi linki ve çerez hiçbir dosyaya girmez.
- İmza anahtarı ve şifreleri hiçbir çıktıya, loga ya da commit'e yazılmaz. Anahtar dosyaları (`*.jks`, `*.keystore`) repoya girmez.
- Oturum çerezleri düz metin olarak dışarı çıkarılmaz, diske yazılmaz ve loglanmaz. Ekrana da yazılmaz.
- Masaüstü reposuna (BurockDoCo) buradan dokunulmaz. BurockDoCo-Download'da sadece Android bölümü, `android-latest.json` ve `android-v…` release'leri değişir; Android release'i asla "Latest" olmaz.
- Yayın adımları ve imza anahtarı: `RELEASING.md`.

## Paket adları

- Gerçek uygulama: `com.burock.doco`
- Debug derlemesi: `com.burock.doco.debug`, gerçek sürümle yan yana durabilir.
- Eski deneme uygulaması (`com.burock.doco.deneme`) artık kullanılmıyor.

## Yapı (`app/src/main/java/com/burock/doco/`)

- `engine`: indirme motoru (yt-dlp, gallery-dl, ffmpeg, kayıt, ön plan servisi, geçmiş, dosya onar, hesaplar). `ui` ya da `data` kullanmaz.
- JavaScript motoru: yt-dlp `app/src/main/js-engine/run.sh` betiğini çalıştırır. Betik QuickJS-ng'yi dener, olmazsa aynı istekte Python paketindeki eski QuickJS'e döner ve nedeni loga yazılır. QuickJS-ng'nin sürümü ve SHA-256 değerleri `app/build.gradle.kts` içinde sabittir, güncellerken lisans dosyası da kontrol edilir.
- Oynatıcı önbelleği: yt-dlp'de kapalı olan bu ayarı `app/src/main/assets/python/doco_yt_dlp.py` açar ve her çalışmada çalıştığını kendisi dener, olmazsa yt-dlp önbelleksiz çalışır. `PlayerCache.kt` son 3 oynatıcıyı tutar. Hata oynatıcıyla ilgiliyse o kayıtları silip isteği bir kez önbelleksiz tekrarlar; ağ hatasında ya da silinmiş videoda kayda dokunmaz.
- yt-dlp sürümü: derleme, günün son sürümünü pakete koyar (`FetchYtDlp`, internet yoksa eldeki kopya, 30 günden eskiyse uyarı). Uygulama ilk açılışta ve sonra haftada bir kendisi günceller (`YtDlpUpdater.kt`); olmazsa eskisiyle çalışır ve bir sonraki açılışta yine dener.
- İndirme akışı: `Extractor.kt` linki okur, `Pipeline.kt` tek işi yapar, `DownloadQueue.kt` sırayı tutar ve diske yazar, `Downloads.kt` bunları `DownloadService.kt` (ön plan servisi ve bildirim) ile birleştirir. Yarım kalan iş `.part` dosyasından sürer. Kalite listesi, biçim seçimi ve dosya adı masaüstündeki Rust koduyla aynı kurallardır (`Formats.kt`, `Post.kt`, `FileNames.kt`); masaüstü değişirse burası da değişir.
- Bağlantı: `Connection.kt` Android'in ağ durumunu dinler. Bağlantı yokken ya da koparsa iş `WAITING` olur ve süreç durdurulur; bağlantı gelince kaldığı yerden sürer. Başlamış bir iş 10 dakika bağlantısız kalırsa `INTERRUPTED` olur. İnternet yokken eklenen link bilgisi alınamadan `WAITING` olarak kuyruğa girer.
- Bildirim düğmeleri (duraklat, devam, iptal) `DownloadService.Buttons` alıcısından geçer; uygulama kapalıyken de kuyruğu ve ekranı hemen günceller, iptal yarım dosyaları siler. Çalışan işler `Runs.kt` içinde; iptal ya da duraklat ile işin bitişi aynı ana gelirse `StopSignal.complete()` hangisinin önce olduğuna karar verir: bitmiş iş dosyası ve geçmişiyle kalır, önce iptal edilenin yarım dosyası silinir. Çoklu gönderide iptal, bitmemiş gönderinin galeriye kaydedilmiş öğelerini de siler; masaüstünde olduğu gibi geride dosya kalmaz. Kaydedilen dosyaların adresleri iş klasöründeki `saved-in` notuna yazılır: uygulama kayıt sırasında öldürülürse sonraki açılış bitmiş dosyayı ikinci kez kaydetmez, yarım kalanı siler.
- Geçmiş: Room (`History.kt`, şema `app/schemas/`). Şema değişirse sürüm artırılır ve göç yazılır. Dosyası silinmiş kayıt ayrıca işaretlenir; [yeniden indir] bitince eski kayıt kalkar.
- Dosya onar: `Repair.kt` planı çıkarır, `RepairRun.kt` ffmpeg ile çalıştırır. Kuyrukta iş olarak durur, servis içinde çalışır, iptal edilebilir. HDR'yi SDR'ye `lut3d` ile çevirir (Android ffmpeg'inde `zscale` yok). Sonuç aynı klasöre ya da MediaStore dosyalarında Movies/Music "Burock DoCo" altına ` (onarıldı)` ekiyle yazılır.
- Uygulamanın güncellenmesi: `AppUpdater.kt`, BurockDoCo-Download'daki `android-latest.json` dosyasını en çok günde bir okur. İnen APK'nın SHA-256 değeri, paket adı, sürümü ve sabitlenmiş imza sertifikası tutmazsa dosya silinir. Kurulumu Android'in kendi ekranı yapar (`UpdateBand.kt`). Debug ve başkasının derlediği kopyalar kendini güncellemez.
- Hesaplar: Instagram ve Facebook girişi `LoginActivity.kt` (WebView) ile yapılır; çerezler `CookieVault.kt` ile Android Keystore anahtarıyla şifreli `no_backup/*.bin` dosyalarında durur. cookies.txt içe aktarılırken sadece bu iki sitenin oturumu alınır, dosyanın kendisi saklanmaz. `AccountCheck.kt` oturumu en çok günde bir ve bir indirme "giriş gerekli" deyince denetler; sadece açık cevap oturumu bitmiş sayar. `Redactor.kt` loglardan oturum bilgisini siler. Giriş sayfası açıkken `login_open` işareti durur; uygulama o sırada öldürülürse sonraki açılış WebView'da kalan şifresiz oturumu siler.
- Paylaş menüsü `ShareActivity.kt` üzerinden gelir ve linki ya da dosyayı `MainActivity`'ye iletir. `MainActivity` bilerek `singleTop`: `singleTask` olsaydı uygulama simgesiyle dönünce açık giriş sayfası kapanırdı.
- İlk açılış ve izinler `ui/FirstStart.kt`; sadece `first_start_done` yokken gösterilir, güncellemede gösterilmez.
- Bileşen lisansları `app/src/main/assets/licenses/` (`index.json` + metinler). Yeni paket eklenince buraya da eklenir.
- Programların çıktısı `lines()` ile değil `outputLines()` ile bölünür: yt-dlp `ERROR:` ile mesajın arasına `\r` koyar.
- Motorun kullanıcıya görünen metinleri `Texts.kt` üzerinden `values/` ve `values-tr/` içinden gelir.
- `data`: ayarlar (DataStore). Dil burada değil, Android'in uygulama dili ayarında durur.
- `ui`: Compose ekranları. Material kullanılmaz; bütün renkler `LocalDocoColors` üzerinden gelir, ekranlara sabit renk yazılmaz.
- `ui/Themes.kt` masaüstündeki `src/js/theme.js` dosyasının karşılığıdır. Masaüstü değişirse `scripts/theme-golden.mjs` ile beklenen değerler yenilenir ve Kotlin tarafı da güncellenir.
- Tasarım kaynağı `design-reference/README.md`. Dokunulan her öğe en az 48 dp, yazılar `sp`, metinler `values/` (İngilizce) ve `values-tr/` içinde.

## Derleme

`gradlew.bat :app:assembleDebug` (JDK 21, Android SDK yolu `local.properties` içinde).
Emülatör için `-Pemulator` eklenir (x86_64). İmzalı sürüm sadece `scripts/build-release.ps1` ile derlenir, çıktısı `dist/` içindedir. Birim testleri: `gradlew.bat :app:testDebugUnitTest`.
gallery-dl derleme sırasında sabit sürüm ve SHA-256 ile PyPI'dan indirilir. Python, ffmpeg ve QuickJS `ytdlnis_packages` ile gelir.
