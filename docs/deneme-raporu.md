# Burock DoCo Android: deneme uygulaması raporu

Tarih: 20 Aralık 2026

## 1. Özet

Burock DoCo'nun temel parçaları Xiaomi 17T Pro'da çalışıyor: YouTube'dan indirme, MP3, dönüştürme, Paylaş menüsü, galeriye kayıt ve ekran kilitliyken indirme. Gerçek uygulamanın önünde engel çıkmadı.

Gerçek uygulamaya başlamadan bilinmesi gerekenler:

- **YouTube çalışıyor ama başlangıcı yavaş.** JavaScript motoru her istekte yaklaşık 13 saniye tutuyor. Daha yeni motorla yaklaşık 9 saniyeye iniyor.
- **Instagram eksik denendi.** Giriş ve tek bir video indirme çalıştı. Fotoğraf, çoklu gönderi ve hikâye denenmedi.
- **Kullanılan kütüphane Kasım 2025'ten beri güncellenmedi.** Başka bir pakete geçip geçmeme kararı bekliyor.

## 2. Baştan beri yapılanlar

1. **Hazırlık.** Bilgisayardaki Android araçları kontrol edildi. yt-dlp, JavaScript motoru ve gallery-dl için kullanılabilecek yollar araştırıldı.
2. **Repo.** `Burak819/BurockDoCo-Android` private olarak açıldı. `DEVELOPMENT.md` ve `.gitignore` eklendi.
3. **Deneme uygulaması.** Kotlin + Jetpack Compose ile tek ekranlık uygulama yazıldı: link kutusu, her deneme için bir düğme ve log alanı. Paket adı `com.burock.doco.deneme`, en düşük Android 10 (API 29), hedef API 37, sadece arm64-v8a, sadece debug imzası.
4. **Emülatör.** Ayrı bir Pixel 10 sanal cihazı oluşturuldu ve denemeler önce orada yapıldı. Emülatör arm64 paketindeki Python ve ffmpeg'i çalıştıramadığı için orada aynı kodun x86_64 kopyası kullanıldı (`-Pemulator` derleme seçeneği). Telefondaki uygulama arm64.
5. **İlk düzeltme.** "1080p" seçimi geniş ekran bir videoda 2560x1072 indirdi. Genişlik sınırı eklendi, aynı video artık 1920x804 iniyor.
6. **Telefon.** Uygulama USB ile kuruldu ve denemeler tekrarlandı. JavaScript motorlarının hızı ölçüldü, video çipinin neden açılmadığı araştırıldı.
7. **İkinci düzeltme.** Çalışmayan video çipi denemesi çıkarıldı. Xiaomi'nin pil sayfası için yönlendirme ve şarj durumu kaydı eklendi.
8. **Elle yapılan testler.** YouTube uygulamasından paylaşma, kablosuz kilitli ekran testi (iki kez), Instagram girişi ve galeri kontrolü telefonda elle yapıldı. Sonuçlar telefondaki kayıtlardan doğrulandı.

Masaüstü repolarına dokunulmadı. Yayın ya da release yapılmadı. Gerçek imza anahtarı oluşturulmadı.

## 3. Sonuç tablosu

| Deneme | Telefon | Emülatör | Not |
|---|---|---|---|
| yt-dlp + Python + ffmpeg | Çalıştı | Çalıştı | Python 3.12.11, ffmpeg 7.1.1 |
| yt-dlp'yi uygulama içinden güncelleme | Çalıştı | Çalıştı | 2025.11.12 → 2026.12.12 |
| YouTube + JavaScript motoru | Çalıştı, yavaş | Çalıştı, yavaş | Uyarı kayboldu |
| 1080p video indirme | Çalıştı | Çalıştı | |
| MP3 indirme | Çalıştı | Çalıştı | |
| Video → MP3 | Çalıştı | Çalıştı | |
| Remux | Çalıştı | Çalıştı | |
| WhatsApp'a çevirme (işlemci) | Çalıştı | Çalıştı | H.264 + AAC, en fazla 1080p |
| WhatsApp'a çevirme (video çipi) | Çalışmadı | Çalışmadı | Bölüm 6 |
| gallery-dl'in çalışması | Çalıştı | Çalıştı | Sürüm 1.32.22, aynı Python içinde |
| Instagram girişi | Çalıştı | Denenmedi | Emülatörde sadece sayfanın açıldığı görüldü |
| Instagram video indirme | Çalıştı | Çalışmadı | Emülatörde girişsiz denendi, Instagram 401 verdi |
| Instagram fotoğraf, çoklu gönderi, hikâye | Denenmedi | Denenmedi | Kayıtlarda yok |
| Paylaş menüsü | Çalıştı | Çalıştı | Telefonda gerçek YouTube uygulamasından, emülatörde komutla. Instagram uygulamasından paylaşma kaydı yok |
| Kayıt yeri: video, ses | Çalıştı | Çalıştı | Albüm telefonda galeride göründü |
| Kayıt yeri: fotoğraf | Denenmedi | Denenmedi | İndirilen fotoğraf olmadı |
| Bildirim izni | Çalıştı | Çalıştı | |
| İlerleme bildirimi ve Durdur | Bakılmadı | Çalıştı | Telefonda servis çalıştı, bildirim ayrıca kontrol edilmedi |
| Pil izni | Çalıştı, farklı | Çalıştı | Xiaomi kendi sayfasını açıyor |
| "Otomatik başlatma" sayfası | Çalıştı | Sayfa yok | Emülatörde uygulama bilgisi sayfası açıldı |
| Ekran kilitli indirme, izinsiz | Çalıştı | Çalıştı | |
| Ekran kilitli indirme, izinli | Çalıştı | Çalıştı | |

Telefon: Xiaomi 17T Pro, Android 16, HyperOS 3.0.311. Emülatör: Pixel 10 profili, Android 16.

## 4. Ölçümler

| Ölçüm | Telefon | Emülatör |
|---|---|---|
| İlk açılış | 0,59 sn | 2,3 sn |
| Araçların ilk kez açılması | 1,2 sn | 6,3 sn |
| 1080p indirme (81 sn'lik video) | 26,5 sn | 52 sn |
| MP3 indirme (aynı video) | 22 sn | 23 sn |
| Video → MP3 | 1,2 sn | 1,4 sn |
| Remux | 0,2 sn | 0,3 sn |
| WhatsApp'a çevirme | 12,7 ve 13,9 sn | 85 sn |

Emülatörde dönüştürme kaynağı 2560x1072, telefonda 1920x804 idi. Bu yüzden bu satırlar birebir karşılaştırılamaz.

| Boyut | Değer |
|---|---|
| Debug APK (arm64) | 92 MB |
| Küçültülmüş, imzasız APK (arm64) | 57,6 MB |
| Telefonda kapladığı alan (debug) | yaklaşık 280 MB |

280 MB'ın yaklaşık 137 MB'ı uygulama, 132 MB'ı açılmış Python ve ffmpeg dosyaları, 10 MB'ı test videosu. Küçültülmüş APK sadece boyut için derlendi, çalıştırılıp denenmedi.

## 5. YouTube ve JavaScript motoru

Kütüphanenin içinde QuickJS (2025-04-26) hazır geliyor. `yt-dlp-ejs` de yt-dlp dosyasının içinde ve yt-dlp ile birlikte güncelleniyor (0.3.1 → 0.9.0). Ayrıca eklemeye gerek kalmadı.

Aynı video, güncel yt-dlp, telefonda:

| | Motorsuz | Motorlu |
|---|---|---|
| Video formatı | 37 | 40 |
| Ses formatı | 12 | 16 |
| 1080p, 1440p, 2160p | Var | Var |
| "JavaScript runtime" uyarısı | Var | Yok |
| Süre | 4,2 sn | 18,4 sn |

Motorsuz halde 8 format eksik: 136 ve 247 (720p), 18 (360p), 256, 258, 328 ve 380 (5.1 ses) ve 773. Yani motor bugün çalışmasa bile 2160p'ye kadar inilebiliyor. Bu tek bir videonun bugünkü sonucu. yt-dlp motorsuz kullanımı desteklemeyi bıraktığını söylediği için buna güvenilmemeli.

Motor hızı, telefonda aynı bulmaca üçer kez çözdürülerek ölçüldü. İki motor da aynı cevabı verdi:

| Motor | Süre |
|---|---|
| QuickJS 2025-04-26 (şu anki) | 12,6-12,8 sn |
| QuickJS-ng 0.18.0 | 9,0-9,1 sn |

Ölçüm sırasında arkada takılı kalmış bir test süreci vardı. Çok az işlemci kullanıyordu ama sayılar yaklaşık kabul edilmeli. Deno'nun Android derlemesi artık var (indirme boyutu yaklaşık 29 MB), hızı ölçülmedi.

## 6. Bulunan sorunlar ve öneriler

| Sorun | Öneri |
|---|---|
| Motor her YouTube isteğinde yaklaşık 13 sn tutuyor | QuickJS-ng'ye geçmek. Format listesini bir kez alıp indirmede yeniden kullanmak. Beklerken ekranda "hazırlanıyor" göstermek |
| `youtubedl-android` Kasım 2025'ten beri güncellenmedi | Karar gerekiyor, bölüm 8 |
| ffmpeg telefonun video çipini açamıyor: pakette sistem kütüphanesinin sahte kopyası var, gerçeğiyle de süreç takılıyor | İşlemciyle çevirme yeterince hızlı. Uzun videolar için Android'in Media3 Transformer aracı denenebilir |
| "1080p" kuralı geniş ekran videoda 1440p sınıfını seçti | Denemede düzeltildi. Gerçek uygulamada dik ve geniş videolar için test yazılmalı |
| Xiaomi pil izni standart pencereyi değil kendi sayfasını açıyor | Uygulama içinde "Kısıtlama yok seç" diye resimli yönlendirme |
| İndirilen 1080p video AV1 biçiminde | Eski cihazlar ve bazı uygulamalar AV1 açamayabilir. Ayarlara "uyumlu biçim (H.264)" seçeneği |
| Instagram giriş sayfasının önbelleği telefonda kalıyor. Çerez değeri içermiyor | Girişten sonra WebView önbelleğini de silmek |
| ffmpeg paketindeki 5 dosya 16 KB bellek sayfalı cihazlarda açılmayabilir (kütüphanenin 365 numaralı kaydı, burada denenmedi) | Güncel paketlere geçmek. Senin telefonun 4 KB kullandığı için etkilenmiyor |
| Android, arka plandaki indirme servisini günde 6 saatle sınırlıyor | Uygulama bu durumda düzgün duruyor. Gerçek uygulamaya "kaldığı yerden devam" eklenmeli |
| `youtubedl-android` GPL-3.0, gallery-dl GPL-2.0 lisanslı | Uygulama dağıtılmadan önce lisans koşulları netleştirilmeli |

## 7. Arka plan ve Instagram ayrıntıları

**Ekran kilitli indirme.** Telefonda kablo çıkarılmışken iki kez denendi. Her 10 saniyede bir kayıt tutuldu:

| | Pil izni yokken | Pil izni varken |
|---|---|---|
| İndirilen | 163 MB'ın tamamı | 163 MB'ın tamamı |
| Toplam süre | 254,8 sn | 254,2 sn |
| Derin uykuda devam etti mi | Evet | Evet |
| Kayıtlarda kesinti | Yok | Yok |

Bu uzunlukta bir indirme için pil izni şart değil. Saatler süren indirme denenmedi. Öneri: izni ilk açılışta zorunlu tutmamak, sadece indirme kesilirse istemek.

**Instagram oturumu.** Giriş Instagram'ın kendi sayfasında yapılıyor, uygulama şifreyi görmüyor. Çerezler telefonun güvenli anahtar deposuyla şifrelenip sadece uygulamanın özel alanında duruyor. gallery-dl'e düz metin dosya yazılmadan aktarılıyor. Testten sonra telefonda arandı: logda ve WebView'in çerez dosyasında oturum çerezi bulunmadı.

## 8. Gerçek uygulama için plan

Değişmeyenler: Kotlin + Compose, Android 10 ve üstü, sadece arm64, yt-dlp + gallery-dl + ffmpeg.

Değişmesi önerilenler:

1. JavaScript motoru olarak QuickJS-ng paketlenmeli.
2. Pil izni zorunlu adım olmamalı.
3. WhatsApp dönüşümü işlemciyle yapılmalı, video çipi sonraya bırakılmalı.
4. yt-dlp güncellemesi uygulamanın içinde kalmalı. Paketle gelen sürüm bir yıldan eski, bu yüzden ilk açılışta güncellenmeli.

**Karar bekleyen konu: kütüphane.**

| | `youtubedl-android` (şu anki) | `ytdlnis_packages` (YTDLnis'in paketleri) |
|---|---|---|
| Durum | Son sürüm Kasım 2025 | YTDLnis ana sürümlerinde kullanıyor |
| Python | 3.12 | 3.14 |
| ffmpeg | 7.1.1 | 9.0.2 |
| Bu telefonda denendi mi | Evet | Hayır |

Öneri: gerçek uygulamaya başlamadan önce `ytdlnis_packages` aynı deneme uygulamasında kısa bir testten geçirilsin. Sorunsuzsa ona geçilsin.

## 9. Açık kalanlar

- Instagram'da tek fotoğraf, çoklu gönderi ve hikâye
- Fotoğrafın `Pictures/Burock DoCo` klasörüne kaydı
- Instagram uygulamasından Paylaş
- `ytdlnis_packages` denemesi

## 10. Deneme uygulamasını kaldırma

1. Uygulamada **Çerezleri sil**'e bas.
2. Ana ekranda **Burock DoCo (deneme)** simgesine basılı tutup **Kaldır**'ı seç. Uygulamanın bütün verileri silinir.
3. İndirilen dosyalar silinmez. İstersen galeriden ve dosya yöneticisinden `Movies/Burock DoCo` ve `Music/Burock DoCo` klasörlerini sil.
4. Instagram'da **Ayarlar › Hesap Merkezi › Şifre ve güvenlik › Giriş yaptığın yerler** bölümünden bu oturumu kapat.
5. Geliştirici seçeneklerinde **USB hata ayıklama**, **USB üzerinden yükle** ve **USB hata ayıklama (güvenlik ayarları)** seçeneklerini kapat.

Açık kalan Instagram denemeleri yapılacaksa kaldırmayı sonraya bırak. Repo silinmiyor, gerçek uygulama bunun üzerine kurulacak.
