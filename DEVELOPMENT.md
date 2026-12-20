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
- Deneme uygulaması: `com.burock.doco.deneme`, sadece debug anahtarıyla imzalanır.

## Derleme

`gradlew.bat :app:assembleDebug` (JDK 21, Android SDK yolu `local.properties` içinde).
gallery-dl derleme sırasında sabit sürüm ve SHA-256 ile PyPI'dan indirilir. Python, ffmpeg ve QuickJS `ytdlnis_packages` ile gelir.
