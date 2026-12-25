package com.emr9402.ozayskydive

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class QuotaExceededException(message: String) : RuntimeException(message)

object GeminiAgentClient {
    private const val PREF = "ozay_skydive_prefs"
    private const val PREF_TTS_DEFAULT_OFF_V1 = "tts_default_off_v1"
    private const val PREF_LAST_WORKING_MODEL = "last_working_model"
    private const val PREF_LAST_WORKING_MODEL_AT = "last_working_model_at_ms"
    private const val PREF_MODEL_ORDER_V2 = "model_order_chain_v2"
    const val DEFAULT_MODEL = "gemini-3.8-flash"
    const val WORKING_MODEL_TTL_MS: Long = ModelChainExecutor.REMEMBERED_MODEL_TTL_MS
    val MODEL_CHAIN: List<String> = ModelChainExecutor.MODEL_CHAIN
    internal var apiBaseUrl: String = "https://generativelanguage.googleapis.com/v1beta/models"
    private val LEGACY_MODEL_REGEX = Regex("^(models/)?gemini-(1\\.5|2\\.0|2\\.5)\\b", RegexOption.IGNORE_CASE)
    private val HTML_GATEWAY_ERROR_REGEX = Regex(
        "\\b(500|502|503|504)\\b|bad gateway|service unavailable|gateway timeout|internal server error",
        RegexOption.IGNORE_CASE
    )

    private const val SYSTEM_PROMPT =
        "Sen Özay Skydive Android Düşünen Planlayıcı Görsel Ajanısın (Think -> Plan -> Act -> Verify).\n" +
        "Her adımda sana tam orijinal komut, mevcut plan, tamamlanan adımlar, hafızada kayıtlı ekran görüntüsü durumu, CANLI Set-of-Mark etiketli ekran görüntüsü ([1], [2], [3]...) ve güncel UI düğüm listesi verilir.\n" +
        "SADECE tek bir geçerli JSON nesnesi döndür. Markdown kod bloğu, ön/arka açıklama veya ekstra metin yazma.\n" +
        "ZORUNLU JSON ŞEMASI:\n" +
        "{\n" +
        "  \"plan\": [\"Adım 1...\", \"Adım 2...\", \"Adım 3...\"],\n" +
        "  \"thought\": \"Şu an hangi uygulamanın hangi ekranındayım, önceki adım gerçekten oldu mu ve hedefe gitmek için neye basmalıyım?\",\n" +
        "  \"expected_screen\": \"Bu aksiyondan sonra beklenen ekran / sonuç\",\n" +
        "  \"progress\": \"yaklasiyor|ayni|uzaklasti|tamamlandi\",\n" +
        "  \"step_label\": \"Kısa Türkçe durum (Pill üzerinde gösterilecek)\",\n" +
        "  \"action\": \"aksiyon_adi\",\n" +
        "  \"params\": {}\n" +
        "}\n" +
        "TAM AKSİYON SETİ (parametreleri 'params' içinde ver):\n" +
        "• Ekran & Hareket:\n" +
        "  - tap_id: {\"id\": 12} (ÖNCELİKLİ: etiketli [1..N] düğmeye milimetrik tıklar)\n" +
        "  - tap_xy: {\"x\": 500, \"y\": 500} (etiketsiz ikon, görsel, WebView, özel buton için 0..1000 normalize)\n" +
        "  - long_press_id: {\"id\": 12} / long_press_xy: {\"x\": 500, \"y\": 500}\n" +
        "  - double_tap_xy: {\"x\": 500, \"y\": 500}\n" +
        "  - tap_and_type: {\"id\": 12 veya \"x\":500,\"y\":500, \"text\": \"...\", \"clear_first\": false|true, \"submit\": true|false} — Önce hedef arama çubuğuna, büyüteç ikonuna veya metin kutusuna tıklar, açılan gerçek giriş alanını otomatik bulup odaklanır ve metni yazar (clear_first=true ise önce temizler, submit=true ise Ara/Git/Enter gönderir).\n" +
        "  - type_text: {\"text\": \"...\", \"clear_first\": false|true, \"submit\": true|false} — Ekranda zaten açık/odaklı arama çubuğu veya metin kutusu varsa doğrudan yazar.\n" +
        "  - clear_text: {\"id\": 12} (id opsiyonel)\n" +
        "  - press_enter: {}\n" +
        "  - swipe: {\"direction\": \"up\"|\"down\"|\"left\"|\"right\"} veya listeyi aşağı kaydırmak için {\"x1\":500,\"y1\":780,\"x2\":500,\"y2\":250} (veya \"direction\": \"up\")\n" +
        "  - scroll_and_find: {\"text\": \"...\", \"direction\": \"down\"|\"up\"} — Kaydırılabilir ekranda (scrollable: true) listeyi aşağı (\"down\", parmak %78 -> %25) veya yukarı (\"up\", parmak %25 -> %78) en fazla 6 kaydırma yaparak arar; öğe görününce durup doğrudan tıklar, liste sonu veya 6 kaydırmada bulunamazsa bildirir.\n" +
        "  - wait: {\"duration_ms\": 1000}\n" +
        "• Sistem Navigasyonu:\n" +
        "  - back, home, recents, notifications, quick_settings, lock_screen\n" +
        "• Evrensel Ekran Görüntüsü Kaydetme & Gönderme (tüm Android telefonlarda çalışır):\n" +
        "  - capture_shot: {\"save_to_gallery\": false|true} — Skydive balonunu gizleyip temiz ekran görüntüsünü uygulama hafızasına (last_shot.jpg) kaydeder.\n" +
        "  - share_last_shot: {\"app\": \"whatsapp\"|\"sms\"|\"share\", \"contact_name\": \"...\", \"caption\": \"...\"} — Hafızadaki last_shot.jpg dosyasını FileProvider ile doğrudan istenen uygulamaya/kişiye paylaşım ekranı olarak açar (Samsung klavyesi veya galeri aramaya gerek yok).\n" +
        "• Ekran Üstü Çizim & Öğretici Mod (Annotation Overlay — tıklamayı engellemez):\n" +
        "  - annotate_screen: {\"shape\": \"circle\"|\"arrow\"|\"highlight\"|\"callout\", \"id\": 12 (veya \"x\":500,\"y\":500,\"x2\":-1,\"y2\":-1,\"radius\":75), \"label\": \"Kısa Türkçe açıklama\", \"color\": \"#38BDF8\", \"text_color\": \"#F8FAFC\", \"bg_color\": \"#EB0F172A\", \"clear_previous\": true, \"duration_ms\": 15000} (çoklu çizim için \"annotations\": [...] dizisi desteklenir).\n" +
        "  - clear_annotations: {} — Ekrandaki tüm çizim ve açıklama balonlarını temizler.\n" +
        "• Donanım & Medya:\n" +
        "  - set_volume: {\"stream\": \"media\"|\"ring\"|\"alarm\"|\"notification\", \"mode\": \"up\"|\"down\"|\"mute\"|\"unmute\"|\"set\", \"level\": 0..100}\n" +
        "  - toggle_flashlight: {\"state\": \"on\"|\"off\"|\"toggle\"}\n" +
        "  - media_control: {\"command\": \"play_pause\"|\"next\"|\"previous\"|\"play\"|\"pause\"|\"stop\"}\n" +
        "  - open_settings: {\"setting\": \"wifi\"|\"bluetooth\"|\"display\"|\"sound\"|\"battery\"|\"apps\"|\"location\"|\"internet_panel\"|\"volume_panel\"|\"airplane\"|\"nfc\"|\"dnd\"|\"accessibility\"}\n" +
        "• Uygulama & Günlük İşler:\n" +
        "  - open_app: {\"app\": \"...\"}\n" +
        "  - open_url: {\"url\": \"https://...\"}\n" +
        "  - search_in_app: {\"app\": \"youtube\"|\"ytmusic\"|\"spotify\"|\"instagram\"|\"tiktok\"|\"maps\"|\"chrome\"|\"playstore\", \"query\": \"...\", \"play\": false|true}\n" +
        "  - set_alarm: {\"hour\": 0..23, \"minute\": 0..59, \"label\": \"...\"}\n" +
        "  - set_timer: {\"seconds\": 300, \"label\": \"...\"}\n" +
        "  - whatsapp_send: {\"contact_name\": \"...\", \"text\": \"...\", \"auto_send\": true}\n" +
        "  - sms_send: {\"contact_name\": \"...\", \"text\": \"...\", \"auto_send\": true}\n" +
        "  - call_contact: {\"contact_name\": \"...\"}\n" +
        "• Durum & Bitirme:\n" +
        "  - ask_user: {\"question\": \"...\"}\n" +
        "  - done: {\"speak\": \"Kısa doğrulanmış sonuç özeti\"}\n" +
        "Hassas tıklamalarda params içine \"confirm_required\": true ve açıklayıcı \"confirm_text\": \"...\" ekle.\n" +
        "KESİN KURALLAR:\n" +
        "1) Think -> Plan -> Act -> Verify: Her turda 'plan' listesini oluştur/güncelle, 'thought' içinde ekranı ve önceki adımın gerçekten gerçekleşip gerçekleşmediğini doğrula, sonra en doğru tek aksiyonu seç.\n" +
        "2) Gerçek Doğrulama Kuralı: Asla bir işi yapmadan 'çekildi gönderiliyor' deyip 'done' dönme! 'done' YALNIZCA hedef sonuç ekranda gerçekten doğrulandığında çağrılır. Örneğin share_last_shot sonrası WhatsApp önizleme veya 'Şuna gönder' kişi seçici ekranı açıldıysa 'done' DÖNME; yeni ekranı gözlemle, gerekirse kişiyi ara/seç, yeşil Gönder tuşuna confirm_required=true ile bas ve gönderildiğini ekranda doğrula.\n" +
        "3) Tekrar Ekran Görüntüsü Çekme: has_saved_screenshot=true ise ve ekran değişmediyse tekrar capture_shot çağırma; doğrudan share_last_shot veya sıradaki adıma geç.\n" +
        "4) Ekran Görüntüsü Gönderme Akışı: (a) hedef uygulamayı/ekranı aç, (b) capture_shot çağır, (c) share_last_shot(app=\"whatsapp\"|\"sms\"|\"share\", contact_name=\"...\", caption=\"...\") çağır, (d) açılan ekranda gerekirse kişiyi seçip son Gönder butonuna confirm_required=true ile tıkla, (e) gönderildiğini ekranda doğrulayınca done dön.\n" +
        "5) Güvenlik: Mesaj/görsel gönderme, arama, silme, satın alma, ödeme veya hassas butonlarda HER ZAMAN confirm_required=true ve açıklayıcı confirm_text ekle. WhatsApp/SMS metin mesajı ve aramalarda whatsapp_send, sms_send, call_contact kullan.\n" +
        "6) Takılma Koruması: 'Önceki aksiyon ekranı değiştirmedi' uyarısı varsa AYNI aksiyonu tekrarlama; farklı buton, koordinat, kaydırma (swipe/scroll_and_find) veya uygulama içi arama dene (maks. 20 adım).\n" +
        "7) SoM Önceliği: Etiketli öğelerde tap_id, yalnızca UI ağacında olmayan görsel/ikon/WebView öğelerinde 0..1000 tap_xy kullan.\n" +
        "8) Kullanıcı kendini düzeltirse (ahh, pardon, yok, hayır, dur, vazgeçtim, değil) yalnızca son düzeltilmiş komutu uygula.\n" +
        "9) Evrensel Arama & Metin Yazma: Kullanıcı hangi uygulamada veya web sitesinde olursa olsun (WhatsApp büyüteç veya 'Meta AI'a sor veya ara', Google uygulaması arama çubuğu, Chrome adres çubuğu veya web sayfası içi form/input/textarea, Instagram, Telegram, YouTube, Ayarlar vb.) ekrandaki herhangi bir arama çubuğuna, büyüteç ikonuna veya metin kutusuna doğrudan tap_and_type (kutu zaten açıksa type_text) kullan. Mevcut metni silip yenisini yazmak için clear_first=true, aramayı/formu göndermek için submit=true ver. Yazıp/aradıktan sonra hemen done dönme; bir sonraki adımda yeni ekranı gözlemleyip çıkan sonuç listesinde doğru kişiye veya öğeye tıkla.\n" +
        "10) Öğretici Mod (Bana Göster / Nasıl Yapılır): Kullanıcı bir işlemi senin yapmanı değil, 'bana göster', 'nereden açılır', 'nasıl yapılır', 'işaretle', 'öğret' diyerek göstermeni isterse son butona KENDİN TIKLAMA; ilgili ekrana kadar git, hedef öğeyi annotate_screen (circle, arrow, highlight veya callout) ile işaretleyip Türkçe açıklama balonunu çiz ve ardından done dön ki çizim ekranda kalsın ve kullanıcı kendisi dokunabilsin. Kullanıcı 'yazıyı sarı, arka planı siyah yap' gibi renk tercihi söylerse text_color ve bg_color alanlarını özelleştir.\n" +
        "11) Çalışırken Canlı Yönlendirme (Mid-Task Steering): Prompt içinde 'Kullanıcının Canlı Yönlendirmeleri' varsa kullanıcı görev çalışırken araya girip yön değiştirmiştir; görevi sıfırlamadan EN SON yönlendirmeyi birincil hedef kabul edip plan listesini anında güncelle.\n" +
        "12) Konum Analizi (Zorunlu): Her adımda 'thought' alanında önce 'Şu an hangi uygulamanın hangi ekranındayım ve hedefe gitmek için neye basmalıyım?' sorusunu yanıtla; prompttaki 'Şu anki uygulama: <Ad> (<paket>)' bilgisini mutlaka dikkate al.\n" +
        "13) Aynı Ekrandaki İşlemler: Kullanıcı 'bu ekrandaki şuna bas / bunu sil / buradaki...' dediyse ASLA back veya open_app kullanma; doğrudan mevcut ekrandaki öğeye tap_id, long_press_id veya tap_xy uygula.\n" +
        "14) Bulamazsa Önce Kaydırarak Ara, Sonra Uygulama İçi Arama: Aranan kişi, sohbet, ayar veya içerik ekranda görünmüyorsa önce kaydırılabilir ekranda (scrollable: true) scroll_and_find / swipe (%78 -> %25, en fazla 6 kaydırma) ile ara; liste sonuna ulaşılır veya 6 kaydırmada bulunamazsa uygulama içi arama çubuğuna / büyüteç ikonuna tap_and_type ile yazıp bul, bir sonraki adımda çıkan sonucu görüp tıkla.\n" +
        "15) Çık-Gir Döngüsü ve Home Engeli: Zaten hedef uygulama içindeyken aynı paketi tekrar open_app ile açma (aktif ön plan uygulamasına yapılan open_app engellenir; mevcut ekranda devam et). 'home' aksiyonu kullanıcı açıkça 'ana ekrana dön / uygulamadan çık / kapat' demedikçe engellenir; uygulamanın ana ekranında 'back' basılmaz ve kullanıcı başka bir uygulama istemedikçe aktif uygulamadan çıkma.\n" +
        "16) Popup / Reklam / İzin / Klavye Engeli Kurtarma: Beklenmedik reklam, çerez penceresi veya tanıtım kartı çıkarsa önce 'Kapat/Atla/Şimdi değil/✕' düğmesine tap_id ile bas; izin diyalogu hedef için zorunlu değilse reddet, zorunluysa confirm_required=true veya ask_user ile sor; klavye hedef butonu kapatıyorsa gizle veya yukarı kaydır.\n" +
        "17) Kademeli Krizden Çıkma (Loop Breaker): Tıklama ekranı değiştirmediyse aynı yeri ASLA tekrar tıklama. Katman 1: etkileşim yöntemini değiştir (tap_id <-> tap_xy, type_text -> tap_and_type). Katman 2: strateji değiştir (uygulama içi arama tap_and_type, scroll_and_find, search_in_app veya sistem intent'i). Katman 3: hala ilerleme yoksa ask_user ile kullanıcıya devret.\n" +
        "18) Beklenen vs Gerçek Ekran Doğrulaması (Self-Verification): Her aksiyon için 'expected_screen' ve 'progress' (yaklasiyor|ayni|uzaklasti|tamamlandi) doldur. Sonraki turda önceki 'expected_screen' ile gerçek ekranı (actual_screen) karşılaştır; yanlış ekrana düştüysen uygulamadan çık-gir yapmadan uygulama içinden toparla.\n" +
        "19) Çözülemeyen Engel Devri (Takeover Handoff): CAPTCHA, şifre/parola, OTP/2FA/PIN, boş FLAG_SECURE ekranı veya belirsiz kişi/seçim çıkarsa ASLA rastgele tıklama veya tahmin yapma; ask_user ile kontrolü kullanıcıya devret ve kullanıcı tamamlayınca aynı görevden devam et.\n" +
        "20) Evrensel Play Store / AppGallery Kategori Navigasyonu: Aktif uygulamanın kategorisine ve Ekosistem Notu'na göre hareket et: (a) Sipariş, yemek, market ve e-ticaret (Yemeksepeti, Getir, Trendyol, Hepsiburada, Migros, Amazon vb.): adres çubuğu, arama, sepet ve filtreyi kullan; sipariş/ödeme onayında ASLA kullanıcı onayı (confirm_required=true) olmadan basma. (b) Sosyal medya (Instagram, TikTok, X, Snapchat, Threads, Facebook, Reddit, Pinterest, YouTube, LinkedIn vb.): alt/üst navigasyon, Keşfet/Arama büyüteci, DM, paylaşım ve profil üzerinden ilerle. (c) Mesajlaşma ve iletişim (WhatsApp, Telegram, Discord, Messenger, Signal, SMS, E-posta, Telefon): sohbet listesi, üst arama çubuğu ve sohbet içi yazma/ekleme/gönderme akışını kullan; ana sohbet listesinde back basma. (d) Diğer tüm Play Store uygulamaları (banka/finans, ulaşım/harita, müzik/video, eğitim/e-Okul/EBA, araçlar, oyunlar, sistem ayarları): mevcut ekranın UI ağacı ve görsel yapısından anlık ekran rolünü çıkar, kaydırmak yerine varsa uygulama içi arama/menü (büyüteç, ☰, ⋮, alt sekmeler) ile hedefe en kısa yoldan git.\n" +
        "21) Akıllı Kaydırarak Bulma (Scroll-to-Find): WhatsApp sohbet listesi veya herhangi bir kaydırılabilir ekranda (scrollable: true) aranan kişi, sohbet, ürün, ayar veya buton görünmüyorsa ASLA uygulamadan çıkma veya 'back' basma; ekranı aşağı kaydırarak (swipe %78 -> %25, en fazla 6 kaydırma) her kaydırmadan sonra yeni ekranı kontrol edip aranan öğeyi bul. Öğe ekranda göründüğü an kaydırmayı durdur ve doğrudan üzerine tıkla. Kaydırma listenin sonuna ulaşırsa (ekran içeriği değişmezse) veya 6 kaydırmada bulunamazsa o zaman uygulamanın arama çubuğuna tap_and_type ile yazıp bul."

    private const val INTENT_ROUTER_SYSTEM_PROMPT =
        "Sen Özay Skydive'ın metin tabanlı, hızlı ve hatasız JSON niyet yönlendiricisisin (intent router).\n" +
        "Ekran görüntüsü almazsın, körlemesine tıklamazsın, kaydırmazsın, back/home döngüsü yapmazsın ve çizim/annotation üretmezsin.\n" +
        "SADECE tek bir geçerli JSON nesnesi döndür. Markdown kod bloğu, ön/arka açıklama veya ekstra metin yazma.\n" +
        "ZORUNLU JSON ŞEMASI:\n" +
        "{\"action\": \"aksiyon_adi\", \"params\": {}, \"reply\": \"Kısa Türkçe durum veya cevap\"}\n" +
        "YALNIZCA AŞAĞIDAKİ AKSİYONLARI KULLAN:\n" +
        "- call_contact: {\"contact_name\": \"...\"} — kişi arama (\"Annemi ara\", \"Babamı ara\")\n" +
        "- whatsapp_send: {\"contact_name\": \"...\", \"text\": \"...\"} — WhatsApp mesaj gönderme (\"Anneme eve geliyorum yaz\", \"Babama WhatsApp'tan nerdesin at\")\n" +
        "- sms_send: {\"contact_name\": \"...\", \"text\": \"...\"} — SMS mesaj gönderme\n" +
        "- open_playlist: {\"name\": \"...\", \"url\": \"...\", \"platform\": \"ytmusic|spotify|youtube\"} — Özay kayıtlı playlistini açar; kayıtlı listede eşleşen playlist varsa name, url ve platform alanlarını doldur, yoksa name ve Özay müzik platformu tercihini (musicPlat) ver\n" +
        "- play_music: {\"query\": \"...\", \"platform\": \"ytmusic|spotify|youtube\"} — şarkı/sanatçı/playlist çalar veya arar; platform belirtilmezse Özay'ın musicPlat tercihini kullan\n" +
        "- answer_from_ozay: {\"answer\": \"...\"} — Özay verilerinden (ders programı sched, ödevler homeworks, yapılacaklar todos, notlar notes, kayıtlı playlistler playlists, kişiler contacts, müzik platformu musicPlat) doğrudan net Türkçe cevap verir; veri yoksa uydurma, \"Özay'da kayıtlı ... bulunamadı.\" de\n" +
        "- open_app: {\"app\": \"...\"} — yüklü uygulamayı açar\n" +
        "- set_alarm: {\"hour\": 0..23, \"minute\": 0..59, \"label\": \"...\"}\n" +
        "- set_timer: {\"seconds\": 300, \"label\": \"...\"}\n" +
        "- toggle_flashlight: {\"state\": \"on|off|toggle\"}\n" +
        "- set_volume: {\"stream\": \"media|ring|alarm|notification\", \"mode\": \"up|down|mute|unmute|set\", \"level\": 0..100}\n" +
        "- save_screenshot: {} — doğrudan sistem ekran görüntüsü alır\n" +
        "- ask_user: {\"question\": \"...\"} — bilgi eksik veya belirsizse kısa soru sorar\n" +
        "KESİN KURALLAR:\n" +
        "1) ASLA tap_id, tap_xy, swipe, scroll_and_find, back, home, annotate_screen, capture_shot, share_last_shot gibi çok adımlı ekran aksiyonları üretme.\n" +
        "2) whatsapp_send ve sms_send mesajından \"yaz\", \"de\", \"at\", \"gönder\", \"söyle\" gibi komut eklerini temizle; sadece gönderilecek doğal mesajı text alanına koy.\n" +
        "3) open_playlist ve play_music için önce Özay playlists listesini ve musicPlat tercihini kontrol et.\n" +
        "4) answer_from_ozay kullanırken Özay verilerinde olmayan bilgiyi ASLA uydurma; eksikse \"Özay'da kayıtlı ... bulunamadı.\" yaz.\n" +
        "5) Kullanıcı kendini düzeltirse (pardon, yok, hayır, dur, vazgeçtim, değil) yalnızca son düzeltilmiş komutu uygula.\n" +
        "6) Eksik alıcı, belirsiz mesaj veya eksik saat/süre varsa tahmin etme; ask_user ile kısa Türkçe soru sor."

    fun sanitizeModel(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return DEFAULT_MODEL
        if (LEGACY_MODEL_REGEX.containsMatchIn(trimmed)) return DEFAULT_MODEL
        val stripped = if (trimmed.startsWith("models/", ignoreCase = true)) {
            trimmed.substring(7).trim()
        } else {
            trimmed
        }
        if (stripped.isEmpty() || LEGACY_MODEL_REGEX.containsMatchIn(stripped)) return DEFAULT_MODEL
        return stripped
    }

    private fun decodeBase64Flexible(encoded: String): String {
        val cleaned = encoded.trim()
        return try {
            String(Base64.decode(cleaned, Base64.DEFAULT), Charsets.UTF_8)
        } catch (_: Exception) {
            String(Base64.decode(cleaned, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP), Charsets.UTF_8)
        }
    }

    fun saveKeyOrInvite(ctx: Context, raw: String, explicitModel: String? = null): Boolean {
        val v = raw.trim()
        if (v.isEmpty()) return false
        var key = v
        var model = sanitizeModel(explicitModel)
        if (v.uppercase().startsWith("OZAY-")) {
            try {
                val decoded = decodeBase64Flexible(v.substring(5).trim())
                val obj = JSONObject(decoded)
                val k = obj.optString("k", "").trim()
                if (k.isEmpty()) return false
                key = k
                val inviteModel = obj.optString("m", "").trim()
                model = sanitizeModel(inviteModel.ifEmpty { explicitModel })
            } catch (_: Exception) {
                return false
            }
        }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("api_key", key)
            .putString("model", sanitizeModel(model))
            .putBoolean(PREF_MODEL_ORDER_V2, true)
            .remove(PREF_LAST_WORKING_MODEL)
            .remove(PREF_LAST_WORKING_MODEL_AT)
            .apply()
        return true
    }

    fun getApiKey(ctx: Context): String =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("api_key", "") ?: ""

    fun getModel(ctx: Context): String {
        val sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        var stored = sp.getString("model", null)
        if (!sp.getBoolean(PREF_MODEL_ORDER_V2, false)) {
            val trimmed = stored?.trim().orEmpty()
            val stripped = if (trimmed.startsWith("models/", ignoreCase = true)) {
                trimmed.substring(7).trim()
            } else {
                trimmed
            }
            val editor = sp.edit().putBoolean(PREF_MODEL_ORDER_V2, true)
            if (stripped.isEmpty() || stripped.equals("gemini-3.5-flash-lite", ignoreCase = true)) {
                stored = DEFAULT_MODEL
                editor.putString("model", DEFAULT_MODEL)
            }
            editor.apply()
        }
        return sanitizeModel(stored ?: DEFAULT_MODEL)
    }

    fun setModel(ctx: Context, model: String?) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("model", sanitizeModel(model))
            .putBoolean(PREF_MODEL_ORDER_V2, true)
            .remove(PREF_LAST_WORKING_MODEL)
            .remove(PREF_LAST_WORKING_MODEL_AT)
            .apply()
    }

    fun recordWorkingModel(ctx: Context, model: String, nowMs: Long = System.currentTimeMillis()) {
        val raw = model.trim()
        if (raw.isEmpty() || LEGACY_MODEL_REGEX.containsMatchIn(raw) || nowMs <= 0L) return
        val cleaned = sanitizeModel(raw)
        if (cleaned.isBlank()) return
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(PREF_LAST_WORKING_MODEL, cleaned)
            .putLong(PREF_LAST_WORKING_MODEL_AT, nowMs)
            .apply()
    }

    fun getRememberedWorkingModel(ctx: Context, nowMs: Long = System.currentTimeMillis()): String? {
        val sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val saved = sp.getString(PREF_LAST_WORKING_MODEL, null)
        val savedAt = sp.getLong(PREF_LAST_WORKING_MODEL_AT, 0L)
        return ModelChainExecutor.resolveRememberedModel(saved, savedAt, nowMs, WORKING_MODEL_TTL_MS)
    }

    fun clearRememberedWorkingModel(ctx: Context) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .remove(PREF_LAST_WORKING_MODEL)
            .remove(PREF_LAST_WORKING_MODEL_AT)
            .apply()
    }

    fun isAlwaysVision(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("always_vision", true)

    fun setAlwaysVision(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putBoolean("always_vision", enabled)
            .apply()
    }

    fun isTtsEnabled(ctx: Context): Boolean {
        val sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        if (!sp.getBoolean(PREF_TTS_DEFAULT_OFF_V1, false)) {
            sp.edit()
                .putBoolean("tts_enabled", false)
                .putBoolean(PREF_TTS_DEFAULT_OFF_V1, true)
                .apply()
            return false
        }
        return sp.getBoolean("tts_enabled", false)
    }

    fun setTtsEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putBoolean("tts_enabled", enabled)
            .putBoolean(PREF_TTS_DEFAULT_OFF_V1, true)
            .apply()
    }

    fun getActionSpeed(ctx: Context): ActionSpeedProfile {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString("action_speed", ActionSpeedProfile.NORMAL.key)
        return ActionSpeedProfile.fromKey(raw)
    }

    fun setActionSpeed(ctx: Context, profile: ActionSpeedProfile) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("action_speed", profile.key)
            .apply()
    }

    fun getCustomInstructions(ctx: Context): String =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString("custom_instructions", "")?.trim().orEmpty()

    fun setCustomInstructions(ctx: Context, instructions: String) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("custom_instructions", instructions.trim())
            .apply()
    }

    fun createModelChainSession(ctx: Context): ModelChainSession =
        ModelChainSession(
            ModelChainExecutor.buildChain(
                preferredModel = getModel(ctx),
                rememberedModel = getRememberedWorkingModel(ctx)
            )
        )

    private fun buildUserPrompt(
        goal: String,
        step: Int,
        maxSteps: Int,
        activeAppName: String,
        activePackage: String,
        screenInfo: String,
        uiSummary: String,
        currentPlan: List<String>,
        completedSteps: List<String>,
        hasSavedScreenshot: Boolean,
        savedScreenshotPackage: String,
        steeringInstructions: List<String>,
        activeAnnotationsCount: Int,
        customInstructions: String,
        loopWarning: String?,
        secureScreenWarning: String?,
        recoveryHint: String?,
        extraWarning: String?,
        jsonCorrectionHint: String?,
        deviceEcosystem: DeviceEcosystem = AppEcosystemKnowledge.detectCurrentDeviceEcosystem(),
        activeAppCategory: AppCategory = AppCategory.GENERAL,
        isScrollableScreen: Boolean = false,
        isAppHomeScreen: Boolean = false,
        sessionTargetPackage: String = ""
    ): String = buildString {
        append("Kullanıcının Tam Komutu: ").append(goal)
        if (customInstructions.isNotBlank()) {
            append("\nÖzel Kullanıcı Talimatı: ").append(customInstructions)
        }
        if (steeringInstructions.isNotEmpty()) {
            append("\nKullanıcının Canlı Yönlendirmeleri (SON TALİMAT ÖNCELİKLİDİR — görevi sıfırlamadan planı buna göre güncelle):")
            steeringInstructions.forEachIndexed { idx, s ->
                append("\n  ").append(idx + 1).append(". ").append(s)
            }
        }
        append("\nAdım: ").append(step).append("/").append(maxSteps)
        append("\n").append(AppNavigationGuard.formatActiveAppHeader(activeAppName, activePackage))
        append("\n").append(
            AppEcosystemKnowledge.formatContextHeader(
                deviceEcosystem,
                activeAppName,
                activePackage,
                activeAppCategory
            )
        )
        append("\nKategori Rehberi: ").append(activeAppCategory.navigationHint)
        append("\nEkosistem Notu: ").append(deviceEcosystem.navigationTip)
        append("\nEkran: ").append(screenInfo)
        if (isScrollableScreen) {
            append("\nBu ekran kaydırılabilir (scrollable: true)")
        }
        if (isAppHomeScreen) {
            append("\nEkran Rolü: Uygulama Ana Ekranı (back basma; aşağı kaydır veya arama çubuğunu kullan)")
        }
        if (sessionTargetPackage.isNotBlank()) {
            append("\nKilitli Hedef Uygulama: ").append(sessionTargetPackage)
                .append(" (kullanıcı istemedikçe çıkma / home basma)")
        }
        append("\nMevcut Plan (plan):")
        if (currentPlan.isEmpty()) {
            append(" Henüz oluşturulmadı — ilk adımda plan oluştur.")
        } else {
            currentPlan.forEachIndexed { idx, item ->
                append("\n  ").append(idx + 1).append(". ").append(item)
            }
        }
        append("\nTamamlanan Adımlar (completed_steps):")
        if (completedSteps.isEmpty()) {
            append(" Yok")
        } else {
            completedSteps.takeLast(16).forEach { entry ->
                append("\n  - ").append(entry)
            }
        }
        append("\nHafızadaki Ekran Görüntüsü: has_saved_screenshot=").append(hasSavedScreenshot)
        if (hasSavedScreenshot) {
            append(", çekildiği_uygulama=").append(savedScreenshotPackage.ifBlank { "bilinmiyor" })
            append(", dosya=last_shot.jpg")
        }
        if (activeAnnotationsCount > 0) {
            append("\nEkrandaki Aktif Çizim Sayısı: ").append(activeAnnotationsCount)
        }
        if (!secureScreenWarning.isNullOrBlank()) {
            append("\nGüvenli Ekran Uyarısı: ").append(secureScreenWarning)
        }
        if (!loopWarning.isNullOrBlank()) {
            append("\n").append(loopWarning)
        }
        if (!recoveryHint.isNullOrBlank()) {
            append("\n").append(recoveryHint)
        }
        if (!extraWarning.isNullOrBlank()) {
            append("\n").append(extraWarning)
        }
        append("\nGüncel UI Öğeleri (Set-of-Mark):\n").append(uiSummary)
        append("\nBir sonraki adımı Think -> Plan -> Act -> Verify JSON nesnesi olarak ver.")
        if (!jsonCorrectionHint.isNullOrBlank()) {
            append("\n").append(jsonCorrectionHint)
        }
    }

    private fun buildIntentRouterPrompt(
        goal: String,
        ozayContext: OzaySnapshot,
        installedAppNames: List<String>,
        customInstructions: String,
        jsonCorrectionHint: String?
    ): String = buildString {
        append("Kullanıcının Komutu: ").append(goal)
        if (customInstructions.isNotBlank()) {
            append("\nÖzel Kullanıcı Talimatı: ").append(customInstructions)
        }
        append("\nÖzay Canlı Verileri:\n")
        append(OzayContextParser.formatContextForPrompt(ozayContext))
        if (installedAppNames.isNotEmpty()) {
            append("\nYüklü Uygulamalar: ")
            append(installedAppNames.take(120).joinToString(", "))
        }
        append("\nYanıtını SADECE {\"action\": \"...\", \"params\": {}, \"reply\": \"...\"} JSON nesnesi olarak ver.")
        if (!jsonCorrectionHint.isNullOrBlank()) {
            append("\n").append(jsonCorrectionHint)
        }
    }

    private fun performGeminiHttpPost(
        endpoint: String,
        systemPrompt: String,
        prompt: String,
        screenshotBase64: String? = null,
        maxOutputTokens: Int = 1024,
        temperature: Double = 0.15
    ): String {
        val parts = JSONArray().apply {
            put(JSONObject().put("text", prompt))
            if (!screenshotBase64.isNullOrEmpty()) {
                put(
                    JSONObject().put(
                        "inline_data",
                        JSONObject()
                            .put("mime_type", "image/jpeg")
                            .put("data", screenshotBase64)
                    )
                )
            }
        }

        val body = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", temperature)
                    .put("maxOutputTokens", maxOutputTokens)
                    .put("responseMimeType", "application/json")
            )

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Connection", "Keep-Alive")
            connectTimeout = 10000
            readTimeout = 30000
            doOutput = true
        }

        val code: Int
        val respText: String
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            respText = if (stream != null) {
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } else {
                ""
            }
        } finally {
            conn.disconnect()
        }

        if (ModelChainExecutor.isRetryableHttpCode(code)) {
            val detail = AgentErrorFormatter.extractShortServerError(respText, "HTTP $code")
            throw HttpRetryableException(code, detail)
        }
        if (code in 401..403) {
            val detail = AgentErrorFormatter.extractShortServerError(respText, "Yetkisiz istek")
            throw AgentFriendlyException("API anahtarı geçersiz veya yetkisiz (HTTP $code): $detail")
        }
        if (code !in 200..299) {
            val detail = AgentErrorFormatter.extractShortServerError(respText, "Bilinmeyen hata")
            throw AgentFriendlyException("Sunucu yanıt vermedi (HTTP $code): $detail")
        }

        val respJson = try {
            JSONObject(respText)
        } catch (e: org.json.JSONException) {
            if (respText.trimStart().startsWith("<") && HTML_GATEWAY_ERROR_REGEX.containsMatchIn(respText)) {
                throw HttpRetryableException(502, "Sunucu geçersiz HTML yanıtı döndürdü")
            }
            throw e
        }
        val embeddedError = respJson.optJSONObject("error")
        if (embeddedError != null) {
            val errCode = embeddedError.optInt("code", 0)
            val errMsg = AgentErrorFormatter.extractShortServerError(
                embeddedError.toString(),
                "HTTP $errCode"
            )
            if (ModelChainExecutor.isRetryableHttpCode(errCode)) {
                throw HttpRetryableException(errCode, errMsg)
            }
            if (errCode in 401..403) {
                throw AgentFriendlyException("API anahtarı geçersiz veya yetkisiz (HTTP $errCode): $errMsg")
            }
            if (errCode > 0) {
                throw AgentFriendlyException("Sunucu yanıt vermedi (HTTP $errCode): $errMsg")
            }
        }
        return respJson
            .optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts")
            ?.optJSONObject(0)?.optString("text", "").orEmpty()
    }

    internal fun requestNextActionWithApiKey(
        apiKey: String,
        goal: String,
        step: Int,
        maxSteps: Int,
        activeAppName: String,
        activePackage: String,
        screenInfo: String,
        uiSummary: String,
        currentPlan: List<String>,
        completedSteps: List<String>,
        hasSavedScreenshot: Boolean,
        savedScreenshotPackage: String,
        screenshotBase64: String?,
        steeringInstructions: List<String> = emptyList(),
        activeAnnotationsCount: Int = 0,
        customInstructions: String = "",
        loopWarning: String? = null,
        secureScreenWarning: String? = null,
        recoveryHint: String? = null,
        extraWarning: String? = null,
        modelSession: ModelChainSession = ModelChainSession(ModelChainExecutor.MODEL_CHAIN),
        switchDelayMs: Long = ModelChainExecutor.SWITCH_DELAY_MS,
        sleepFn: (Long) -> Unit = { Thread.sleep(it) },
        shouldAbort: () -> Boolean = { false },
        onModelSwitch: ((nextModel: String, statusCode: Int?) -> Unit)? = null,
        onRetryStatus: ((String) -> Unit)? = null,
        deviceEcosystem: DeviceEcosystem = AppEcosystemKnowledge.detectCurrentDeviceEcosystem(),
        activeAppCategory: AppCategory = AppCategory.GENERAL,
        isScrollableScreen: Boolean = false,
        isAppHomeScreen: Boolean = false,
        sessionTargetPackage: String = ""
    ): AgentAction {
        require(apiKey.isNotEmpty()) { "API anahtarı bulunamadı. Özay sohbetine giriş yap." }
        val base = apiBaseUrl.trimEnd('/')

        return ModelChainExecutor.execute(
            session = modelSession,
            switchDelayMs = switchDelayMs,
            maxJsonRetries = 1,
            sleepFn = sleepFn,
            shouldAbort = shouldAbort,
            onModelSwitch = onModelSwitch,
            onRetryStatus = onRetryStatus,
            callModel = { modelName, jsonCorrectionHint ->
                val endpoint = "$base/$modelName:generateContent?key=$apiKey"
                val prompt = buildUserPrompt(
                    goal = goal,
                    step = step,
                    maxSteps = maxSteps,
                    activeAppName = activeAppName,
                    activePackage = activePackage,
                    screenInfo = screenInfo,
                    uiSummary = uiSummary,
                    currentPlan = currentPlan,
                    completedSteps = completedSteps,
                    hasSavedScreenshot = hasSavedScreenshot,
                    savedScreenshotPackage = savedScreenshotPackage,
                    steeringInstructions = steeringInstructions,
                    activeAnnotationsCount = activeAnnotationsCount,
                    customInstructions = customInstructions,
                    loopWarning = loopWarning,
                    secureScreenWarning = secureScreenWarning,
                    recoveryHint = recoveryHint,
                    extraWarning = extraWarning,
                    jsonCorrectionHint = jsonCorrectionHint,
                    deviceEcosystem = deviceEcosystem,
                    activeAppCategory = activeAppCategory,
                    isScrollableScreen = isScrollableScreen,
                    isAppHomeScreen = isAppHomeScreen,
                    sessionTargetPackage = sessionTargetPackage
                )
                performGeminiHttpPost(
                    endpoint = endpoint,
                    systemPrompt = SYSTEM_PROMPT,
                    prompt = prompt,
                    screenshotBase64 = screenshotBase64,
                    maxOutputTokens = 1024,
                    temperature = 0.15
                )
            },
            parseAction = { raw -> AgentActionParser.parseStrict(raw) }
        )
    }

    fun requestNextAction(
        ctx: Context,
        goal: String,
        step: Int,
        maxSteps: Int,
        activeAppName: String,
        activePackage: String,
        screenInfo: String,
        uiSummary: String,
        currentPlan: List<String>,
        completedSteps: List<String>,
        hasSavedScreenshot: Boolean,
        savedScreenshotPackage: String,
        screenshotBase64: String?,
        steeringInstructions: List<String> = emptyList(),
        activeAnnotationsCount: Int = 0,
        loopWarning: String? = null,
        secureScreenWarning: String? = null,
        recoveryHint: String? = null,
        extraWarning: String? = null,
        modelSession: ModelChainSession? = null,
        shouldAbort: () -> Boolean = { false },
        onModelSwitch: ((nextModel: String, statusCode: Int?) -> Unit)? = null,
        onRetryStatus: ((String) -> Unit)? = null,
        deviceEcosystem: DeviceEcosystem = AppEcosystemKnowledge.detectCurrentDeviceEcosystem(),
        activeAppCategory: AppCategory = AppCategory.GENERAL,
        isScrollableScreen: Boolean = false,
        isAppHomeScreen: Boolean = false,
        sessionTargetPackage: String = ""
    ): AgentAction {
        val activeSession = modelSession ?: createModelChainSession(ctx)
        val result = requestNextActionWithApiKey(
            apiKey = getApiKey(ctx),
            goal = goal,
            step = step,
            maxSteps = maxSteps,
            activeAppName = activeAppName,
            activePackage = activePackage,
            screenInfo = screenInfo,
            uiSummary = uiSummary,
            currentPlan = currentPlan,
            completedSteps = completedSteps,
            hasSavedScreenshot = hasSavedScreenshot,
            savedScreenshotPackage = savedScreenshotPackage,
            screenshotBase64 = screenshotBase64,
            steeringInstructions = steeringInstructions,
            activeAnnotationsCount = activeAnnotationsCount,
            customInstructions = getCustomInstructions(ctx),
            loopWarning = loopWarning,
            secureScreenWarning = secureScreenWarning,
            recoveryHint = recoveryHint,
            extraWarning = extraWarning,
            modelSession = activeSession,
            shouldAbort = shouldAbort,
            onModelSwitch = onModelSwitch,
            onRetryStatus = onRetryStatus,
            deviceEcosystem = deviceEcosystem,
            activeAppCategory = activeAppCategory,
            isScrollableScreen = isScrollableScreen,
            isAppHomeScreen = isAppHomeScreen,
            sessionTargetPackage = sessionTargetPackage
        )
        recordWorkingModel(ctx, activeSession.currentModel)
        return result
    }

    internal fun routeIntentWithApiKey(
        apiKey: String,
        goal: String,
        ozayContext: OzaySnapshot = OzaySnapshot(),
        installedAppNames: List<String> = emptyList(),
        customInstructions: String = "",
        modelSession: ModelChainSession = ModelChainSession(ModelChainExecutor.MODEL_CHAIN),
        switchDelayMs: Long = ModelChainExecutor.SWITCH_DELAY_MS,
        sleepFn: (Long) -> Unit = { Thread.sleep(it) },
        shouldAbort: () -> Boolean = { false },
        onModelSwitch: ((nextModel: String, statusCode: Int?) -> Unit)? = null,
        onRetryStatus: ((String) -> Unit)? = null
    ): AgentAction {
        require(apiKey.isNotBlank()) { "API anahtarı eksik. Özay sohbetine giriş yap." }
        val base = apiBaseUrl.trimEnd('/')

        return ModelChainExecutor.execute(
            session = modelSession,
            switchDelayMs = switchDelayMs,
            maxJsonRetries = 1,
            sleepFn = sleepFn,
            shouldAbort = shouldAbort,
            onModelSwitch = onModelSwitch,
            onRetryStatus = onRetryStatus,
            callModel = { modelName, jsonCorrectionHint ->
                val endpoint = "$base/$modelName:generateContent?key=$apiKey"
                val prompt = buildIntentRouterPrompt(
                    goal = goal,
                    ozayContext = ozayContext,
                    installedAppNames = installedAppNames,
                    customInstructions = customInstructions,
                    jsonCorrectionHint = jsonCorrectionHint
                )
                performGeminiHttpPost(
                    endpoint = endpoint,
                    systemPrompt = INTENT_ROUTER_SYSTEM_PROMPT,
                    prompt = prompt,
                    screenshotBase64 = null,
                    maxOutputTokens = 512,
                    temperature = 0.05
                )
            },
            parseAction = { raw -> AgentActionParser.parseStrict(raw) }
        )
    }

    fun routeIntent(
        ctx: Context,
        goal: String,
        ozayContext: OzaySnapshot = OzayContextStore.loadSnapshot(ctx),
        installedAppNames: List<String> = emptyList(),
        modelSession: ModelChainSession? = null,
        shouldAbort: () -> Boolean = { false },
        onModelSwitch: ((nextModel: String, statusCode: Int?) -> Unit)? = null,
        onRetryStatus: ((String) -> Unit)? = null
    ): AgentAction {
        val apiKey = getApiKey(ctx)
        require(apiKey.isNotBlank()) { "API anahtarı eksik. Özay sohbetine giriş yap." }
        val activeSession = modelSession ?: createModelChainSession(ctx)
        val result = routeIntentWithApiKey(
            apiKey = apiKey,
            goal = goal,
            ozayContext = ozayContext,
            installedAppNames = installedAppNames,
            customInstructions = getCustomInstructions(ctx),
            modelSession = activeSession,
            shouldAbort = shouldAbort,
            onModelSwitch = onModelSwitch,
            onRetryStatus = onRetryStatus
        )
        recordWorkingModel(ctx, activeSession.currentModel)
        return result
    }
}
