# Özay Skydive Android — Kurulum Rehberi

## Yol 1: Sadece Telefondan (PC ve Android Studio Olmadan — GitHub Actions)
1. Telefon tarayıcısından GitHub'da yeni bir repo aç (ör. `ozay-skydive-android`).
2. Bu zip içindeki tüm dosya ve klasörleri (`.github/workflows/build-apk.yml` dahil) repoya yükle.
3. Reponun üst menüsünden **Actions** sekmesine gir → **Build Ozay Skydive APK** çalışmasını bekle (~2–3 dk).
4. Yeşil tik çıkınca içine gir, en alttaki **Artifacts** bölümünden **`ozay-skydive-apk`** dosyasını indir, zip'ten çıkan `app-debug.apk`'yı telefonuna kur.

## Yol 2: Ev Bilgisayarında Android Studio İle
1. Ücretsiz [Android Studio](https://developer.android.com/studio)'yu kur ve **Open** ile `ozay-android-skydive` klasörünü aç.
2. Gradle Sync bitince **Build → Build Bundle(s) / APK(s) → Build APK(s)** tıkla.
3. `app/build/outputs/apk/debug/app-debug.apk` dosyasını telefonuna atıp kur.

## Telefonda İlk Açılış
- **Özay Davet Kodunu (`OZAY-...`)** veya Gemini API anahtarını kaydet.
- **1. Mikrofon**, **2. Üstte Göster** ve **3. Erişilebilirlik (Özay Skydive Ekran Kontrolü)** izinlerini aç.
- Android 13+'ta Erişilebilirlik kilitli görünürse: Telefon Ayarları → Uygulamalar → Özay Skydive → sağ üst üç nokta → **Kısıtlı ayarlara izin ver** seçeneğini açıp tekrar Erişilebilirlik'e dön.
