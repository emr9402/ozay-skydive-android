# Özay Skydive — Windows PC Sürümü

**Özay Skydive (PC)**, OpenAI ChatGPT Skydive masaüstü deneyiminden esinlenen; `gemini-3.5-flash-lite` tabanlı, **Think → Plan → Act → Verify** planlayıcılı, tıklamayı arkaya geçiren **Öğretici Mod** katmanlı ve güvenli bir Windows ekran kontrol ajanıdır.

---

## Öne Çıkan Özellikler

- **Yüzen Cam Pill (Top-Center):** Ekranın üst ortasında süzülür; sol üst, üst orta veya sağ üst köşelere manyetik olarak sürüklenip yapışabilir, `−` ile kompakt `✦ Skydive` Orb'a küçülebilir.
- **Kesintisiz Ses ↔ Yazı Geçişi (`Ctrl+D`):** Aynı oturum içinde taslağınızı kaybetmeden sesli ve yazılı giriş arasında anında geçiş yapabilirsiniz.
- **Çalışırken Araya Girme (Mid-Task Live Steering):** Görev sürerken yeni sesli veya yazılı yönlendirme gönderdiğinizde aktif görev sıfırlanmadan plana ve hafızaya eklenir.
- **Tıklamayı Arkaya Geçiren Öğretici Mod (Annotation Overlay):** `WS_EX_LAYERED | WS_EX_TRANSPARENT` şeffaf tam ekran katman ile *"bana göster / nasıl yapılır / nereden açılır"* sorularında tıklamak yerine hedefe **daire, ok, vurgu** ve **özelleştirilebilir renkli açıklama balonu** çizer.
- **Kullanıcı Devralma & Acil Durdurma:**
  - `Ctrl+Space` → Yüzen Pill'i aç / küçült.
  - `Ctrl+D` → Ses ↔ Yazı geçişi (yazılı taslağı korur).
  - **1 sn içinde çift `Esc`** → Görevi anında durdur ve çizimleri temizle.
  - **Fare / klavye hareketi** → Fiziksel fareyi oynattığınızda veya tuşa bastığınızda ajan anında duraklar; kontrol her zaman sizdedir.
- **Türkçe Karakter Güvenli Yazma:** `pyperclip` + `Ctrl+V` ile `ğüşiöçĞÜŞİÖÇ` karakterleri bozulmadan yazılır; önceki pano içeriği 400 ms sonra otomatik geri yüklenir.
- **Hız Profilleri:** `🐢 Yavaş`, `⚖️ Normal`, `🚀 Turbo` modlarıyla fare hareket hızı ve adım arası bekleme ayarlanabilir.
- **Zorunlu Onay Çubuğu:** Mesaj/e-posta gönderme, dosya silme, ödeme veya `confirm_required: true` içeren hassas adımlardan önce `[✓ Onayla] / [✕ İptal]` onayı ister.
- **Gizlilik & Sıfır Kalıntı:** Ekran görüntüleri ve mikrofon ses tamponu yalnızca RAM'de işlenir, diske `.wav` veya kalıcı görüntü yazılmaz; görev sonunda ve kapanışta bellek temizlenir. Varsayılan TTS kapalıdır (`tts_enabled = false`) ve arka planda sürekli uyandırma kelimesi dinlemesi yoktur.

---

## Kurulum ve Başlatma (Tek Tık)

1. Windows 10/11 bilgisayarınızda Python 3.10+ kurulu olduğundan emin olun (`Add Python to PATH` işaretli).
2. **`kur_ve_baslat.bat`** dosyasına çift tıklayın.
   - Otomatik olarak `.venv` sanal ortamını oluşturur, `requirements.txt` bağımlılıklarını kurar ve **Özay Skydive**'ı başlatır.

### API Anahtarı / Davet Kodu

Kod içine hiçbir API anahtarı gömülü değildir. Anahtarı iki yoldan verebilirsiniz:

1. **İlk Açılış Ayarlar Penceresi (`⚙`):** Ham Gemini API anahtarınızı veya `OZAY-...` davet kodunuzu girin. Değer yalnızca yerel (ve `.gitignore` ile korunan) `pc-skydive/config.json` dosyasına kaydedilir.
2. **Ortam Değişkeni:**
   ```bat
   set OZAY_API_KEY=SIZIN_ANAHTARINIZ
   kur_ve_baslat.bat
   ```
   (Alternatif olarak `GEMINI_API_KEY` de desteklenir.)

> Eski `OZAY-...` davet kodlarındaki `gemini-1.5 / 2.0 / 2.5` model adları otomatik olarak `gemini-3.5-flash-lite` değerine yükseltilir.

---

## Manuel Kurulum & Kendi Kendini Test

```bat
cd pc-skydive
python -m venv .venv
.venv\Scripts\python.exe -m pip install -r requirements.txt
.venv\Scripts\python.exe ozay_skydive_pc.py --self-test
.venv\Scripts\python.exe ozay_skydive_pc.py
```

---

## Kısayollar Özeti

| Kısayol / Eylem | İşlev |
| --- | --- |
| `Ctrl+Space` | Yüzen Skydive Pill'i göster / gizle |
| `Ctrl+D` | Ses ↔ Yazı modu geçişi (taslağı korur) |
| Çift `Esc` (1 sn içinde) | Aktif görevi anında iptal et ve çizimleri temizle |
| Fareyi oynatma / tuşa basma | Anında kullanıcı devralma (otomatik duraklatma) |
| `■` | Pill üzerinden acil durdur |
| `🧹` | Ekrandaki tüm Öğretici Mod çizimlerini temizle |
| `🐢 / ⚖️ / 🚀` | İşlem ve fare hızını değiştir |

---

## Otomatik Ücretsiz Model Zinciri & Krizden Çıkma Motoru

- **Ücretsiz Model Zinciri (`MODEL_CHAIN`):** `gemini-3.5-flash-lite` → `gemini-3.8-flash` → `gemini-helium` → `gemini-3.6-flash` → `gemini-3.1-flash-lite`.
- **Sıfır Hatalı Aksiyon Garantisi:** `HTTP 503 / 500 / 502 / 504 / 429 / 404` veya bağlantı zaman aşımında ekrana hiçbir tıklama/tuş basma yapılmaz; 600 ms beklenerek sıradaki ücretsiz modele geçilir, çalışan model görev boyunca yapışkan (sticky) tutulur ve Pill üzerinde `Yedek model: ...` gösterilir. Tüm modeller yanıt vermezse tam HTTP kodu + kısa sunucu mesajı bildirilir.
- **Optimize Görüntü Sıkıştırma:** Ekran görüntüleri RAM içinde en fazla `720px` genişlikte ve `%72` JPEG kalitesinde sıkıştırılır.
- **Kademeli Kurtarma (Loop Breaker & Reflection):** Her adımda `expected_screen` ve `progress` takip edilir; aynı ekran ve aksiyon 2 kez tekrarlanmaz (`Esc`, `double_click`, `Ctrl+F`/`Ctrl+L`, `scroll` alternatifleri devreye girer), açık uygulamaya tekrar `open_app` çağrılmaz ve salınım döngüleri tespit edilir.
- **Temiz Devir / Devam (Takeover Handoff):** Windows Güvenliği/UAC, CAPTCHA, şifre/2FA veya çözülemeyen takılma durumunda ajan duraklar ve `[▶ Devam Et] / [✕ İptal]` çubuğuyla kontrolü size devreder; bu sürede fare/klavye hareketiniz iptal sayılmaz, işiniz bitince aynı görev kaldığı yerden sürer.

---

## Gizlilik Notları

- `pc-skydive/config.json`, `.venv/`, ve `__pycache__/` klasörleri `.gitignore` içindedir; API anahtarınız repoya asla gönderilmez.
- `sounddevice` + `numpy` ile mikrofon verisi doğrudan bellek içi `AudioData` olarak işlenir (Windows'ta C++ Build Tools / PyAudio derlemesi gerekmez).
- `capture_shot` geçici olarak `tempfile` kullanır ve çıkışta / `clear` işleminde silinir.
