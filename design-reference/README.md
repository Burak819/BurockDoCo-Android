# Burock DoCo Android: tasarım referansı (1.0)

Bu klasördeki HTML dosyaları tarayıcıda açılır. Ölçüler **dp** cinsindendir (1 px = 1 dp). Sekme ve kuyruk bağlantıları çalışır, dosyalar arasında gezilebilir.

Görünüm masaüstündeki **Terminal** tasarımının mobile uyarlanmış hali. Font JetBrains Mono, renkler masaüstüyle aynı.

| Klasör | İçerik |
|---|---|
| `phone/` | Telefon dikey (varsayılan), 360 dp genişlik. 11 ekran. |
| `landscape/` | Telefon yatay, 800×360 dp. 9 ekran. |
| `tablet/` | Tablet, 1280×800 dp. 9 ekran. |
| `icons/` | Uygulama simgesi, temalı simge, bildirim simgesi, açılış ekranı ve SVG kaynakları. |

Ekranlar her klasörde aynı sırayla numaralı: 01 ilk açılış · 02 izinler · 03 İndir boş · 04 İndir link girildi · 05 indiriliyor · 06 kuyruk paneli (sadece telefon dikey) · 07 Geçmiş · 08 Araçlar · 09 Ayarlar · 10 özel tema · 11 renk seçici (sadece telefon dikey).

**Not:** Çizimlerdeki yazıları ve örnek verileri (video başlıkları, @kullanici, boyutlar, yüzdeler) uygulamanın gerçek verileri dolduracak. Telefon sistem çubukları çizilmedi; uygulama kenardan kenara (edge-to-edge) çizilir ve kenar boşlukları sistem çubuklarına göre bırakılır.

## Düzenler (Android pencere boyutu sınıfları)

| Sınıf | Genişlik | Düzen |
|---|---|---|
| Dar | < 600 dp | Sekmeler **altta** (İNDİR, GEÇMİŞ, ARAÇLAR, AYARLAR). Kuyruk: alttaki ilerleme şeridine dokununca **alttan açılan panel**. |
| Orta | 600–840 dp | Sekmeler **solda dikey şeritte**; şeridin tepesinde `DOCO█`. İndirme sırasında kuyruk **sağda sabit panel**. |
| Geniş | > 840 dp | Masaüstüne en yakın: üstte `burock@doco:~/…$` satırı ve sekmeler, ortalı içerik sütunu, sağda kuyruk paneli. |

## Kararlar

### Genel
- Sekme etiketleri: **İNDİR, GEÇMİŞ, ARAÇLAR, AYARLAR** (masaüstündeki F1–F4 yok).
- İndir başlığı: **`BUROCK_DOCO█`**, büyük harf. İmleç vurgu renginde, ~1,06 sn döngüyle keskin yanıp söner (solma yok). Animasyonlar kapalıysa sabit durur.
- Yatay düzende sol üstteki **`DOCO█` imleci de vurgu rengini kullanır** (özel temada da).
- Bütün renkler temadan gelir; vurgu rengi sabit yazılmaz. Başarı/bağlı durumları yeşil (`--success`, koyu temada #39FF88).
- Dokunulan her öğe en az **48 dp** (küçük satır içi bağlantılar en az 44 dp).
- Yazılar `sp` ile; telefonun yazı boyutu %200'e kadar büyütüldüğünde taşma olmamalı.

### Ekran yönü
- Ayarlar › görünüm › ekran yönü: **dikey (varsayılan) / yatay / otomatik**.
- "Yatay" uygulamayı yatayda kilitler; "otomatik" telefonun döndürme ayarına uyar.
- Tabletlerde ve açık katlanabilirlerde ayar ne olursa olsun telefonun yönüne uyulur (Android 16 büyük ekranda yön kilidini zaten yok sayıyor). Ayarlar'da bunu söyleyen not var: "tablette her zaman otomatik".

### Mod
- Ayarlar › görünüm › mod: **sistem (varsayılan) / koyu / açık**. "Sistem" telefonun karanlık moduna uyar (masaüstündeki gibi).

### İndir
- Paylaş menüsünden gelince uygulama doğrudan **04 link girildi** ekranıyla açılır; ayrı bir paylaş ekranı yok.
- Pano: Android arka planda panoyu okuyamaz. Uygulama açıldığında panoda link varsa "panoda bir link var [KULLAN]" kartı gösterilir (Ayarlar › indirme › pano).
- **Video biçimi varsayılanı: uyumlu (H.264).** "En iyi kalite (AV1/VP9)" Ayarlar'dan ve İndir ekranından seçilebilir.
- "1080p" seçimi masaüstüyle **aynı kuralı** izlemeli (geniş ekran videoda ne indirileceği iki uygulamada aynı olsun).
- YouTube'un "hazırlanıyor" adımı (~10 sn) kuyrukta görünür: "YouTube bu adımda 10 sn kadar bekletebilir".

### Kuyruk ve arka plan
- Durumlar: hazırlanıyor · indiriliyor (yüzde, hız, kalan süre, [duraklat] [iptal]) · sırada · **kesildi** · bitti.
- **Kesildi** durumunda: [kaldığı yerden devam] ve [nasıl düzeltirim?] (pil ayarlarına yönlendirir). Android'in günlük ~6 saat arka plan sınırı için de kaldığı yerden devam şart.
- İndirmeler ilerleme bildirimli ön plan servisinde çalışır. Bildirimde [DURAKLAT] [İPTAL].

### İlk açılış ve izinler
- 01: kurulum günlüğü (Python/ffmpeg, JavaScript motoru, **yt-dlp ilk açılışta güncellenir**). Bitene kadar DEVAM pasif.
- 02: üç izin, **hepsi isteğe bağlı**, atlanabilir: [1] bildirimler · [2] pil kısıtlaması · [3] otomatik başlatma (sadece Xiaomi'de görünür).
- Xiaomi pil sayfası küçük bir şemayla anlatılır: "Kısıtlama yok ← bunu seç".
- İzin verilmezse indirme kesildiğinde kuyrukta uyarı çıkar. İzinler sonradan Ayarlar › arka plan'dan da verilebilir.

### Hesaplar (masaüstüyle aynı)
- **IG instagram** ve **FB facebook**. TikTok girişi yok.
- Bağlıysa: yeşil nokta + "bağlı · @kullanıcıadı" ve [kaldır]. Değilse: boş daire + "bağlı değil" ve [bağla]. Facebook'un altında "gruplardaki videolar için gerekli".
- **cookies.txt içe aktar · gelişmiş** [dosya seç].
- Not metni: "giriş uygulamanın kendi penceresinde yapılır · şifren kaydedilmez, sadece oturum bilgisi bu telefonda şifreli saklanır". Girişten sonra WebView önbelleği de temizlenir.

### Temalar
- Hazır: amber (varsayılan), fosfor, buz, teleks. Renkler masaüstündeki `theme.js` ile aynı.
- **Özel tema** (10, 11): masaüstündeki mantık. İki renk seçilir: **arka plan** ve **vurgu**; kalan renkler bunlardan türetilir (masaüstündeki `customBase` / `themeVars`).
  - Üstte canlı önizleme; altında okunaklılık kontrolü ("✓ yazılar okunaklı" ya da uyarı). Kontrol masaüstündeki `readabilityProblem` ile aynı.
  - Her renk için masaüstündeki 6 hazır renk + **[+]** + HEX kutusu.
  - [+] telefonda alttan **renk seçici** açar (renk alanı, ton çubuğu, HEX, [iptal] [SEÇ]); seçerken uygulama canlı değişir. Tablette panel ortada açılır.
  - Renkler hemen uygulanır, ayrıca kaydet düğmesi yok.

### Ayarlar bölümleri
görünüm (tema, mod, ekran yönü, dil) · indirme (video biçimi, varsayılan kalite, kayıt yeri, pano) · hesaplar · arka plan (pil, otomatik başlatma, bildirimler) · güncelleme (uygulama sürümü, yt-dlp haftalık, [güncellemeleri denetle]) · hakkında (lisans GPL-3.0, kaynak kodu, bileşen lisansları).

### Kayıt yerleri
Video `Movies/Burock DoCo`, ses `Music/Burock DoCo`, fotoğraf `Pictures/Burock DoCo` (MediaStore). Galeride indirme anına göre sıralanır.

## Simgeler (`icons/`)
- **Uygulama simgesi (uyarlanabilir):** A5. `ic_launcher_background.svg` düz #0B0A08; `ic_launcher_foreground.svg` Do/Co ve ok, **66 dp güvenli bölgenin içinde**. Yazılar SVG'de font olarak duruyor: uygulamaya koymadan önce JetBrains Mono ExtraBold (800) ile **path'e çevrilmeli**.
- **Tek renkli simge (temalı simgeler, Android 13+):** `ic_launcher_monochrome.svg`, aynı şekil tek renk.
- **Bildirim simgesi: B1 (seçildi).** `ic_notification.svg`, 24 dp beyaz siluet: ok + taban çizgisi. Bildirimde vurgu rengi (amber) ile renklendirilir.
- **Açılış ekranı:** Android 12+ splash API; zemin #0B0A08, ortada uyarlanabilir simge. Ek yazı yok.
