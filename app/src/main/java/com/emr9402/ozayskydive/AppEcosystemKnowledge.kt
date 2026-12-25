package com.emr9402.ozayskydive

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import java.util.Locale
import kotlin.math.abs

enum class DeviceEcosystem(
    val displayName: String,
    val romLabel: String,
    val launcherPackages: Set<String>,
    val navigationTip: String
) {
    SAMSUNG_ONE_UI(
        displayName = "Samsung One UI",
        romLabel = "One UI",
        launcherPackages = setOf(
            "com.sec.android.app.launcher",
            "com.samsung.android.app.launcher"
        ),
        navigationTip = "One UI'da üst arama ve Seçenekler menüsünü kullan; kenar paneline yanlışlıkla dokunmamaya dikkat et."
    ),
    HUAWEI_EMUI_HARMONY(
        displayName = "Huawei EMUI/HarmonyOS",
        romLabel = "EMUI/HarmonyOS",
        launcherPackages = setOf(
            "com.huawei.android.launcher",
            "com.hihonor.android.launcher"
        ),
        navigationTip = "EMUI/HarmonyOS'ta Google servisleri yerine AppGallery ve Petal Haritalar bulunabilir; sistem uyarı metinlerini kontrol et."
    ),
    XIAOMI_MIUI_HYPEROS(
        displayName = "Xiaomi MIUI/HyperOS",
        romLabel = "MIUI/HyperOS",
        launcherPackages = setOf(
            "com.miui.home",
            "com.mi.android.globallauncher",
            "com.xiaomi.launcher"
        ),
        navigationTip = "MIUI/HyperOS'ta ayarlar grupludur ve açılır güvenlik pencereleri çıkabilir; art arda geri basmadan önce ekranın yüklenmesini bekle."
    ),
    OPPO_REALME_COLOROS(
        displayName = "Oppo/Realme ColorOS",
        romLabel = "ColorOS/OxygenOS/RealmeUI",
        launcherPackages = setOf(
            "com.oppo.launcher",
            "com.coloros.launcher",
            "com.oplus.launcher",
            "com.realme.launcher",
            "net.oneplus.launcher",
            "com.oneplus.launcher"
        ),
        navigationTip = "ColorOS/OxygenOS/RealmeUI'da akıllı kenar çubuğu ve kayan pencereler odağı bozabilir; aktif uygulama penceresinde olduğunu doğrula."
    ),
    VIVO_FUNTOUCH(
        displayName = "Vivo FuntouchOS/OriginOS",
        romLabel = "FuntouchOS/OriginOS",
        launcherPackages = setOf(
            "com.bbk.launcher2",
            "com.vivo.launcher"
        ),
        navigationTip = "FuntouchOS/OriginOS'ta izin pencereleri üstte açılabilir; ana ekrana düşmemek için uygulama içi geri okunu tercih et."
    ),
    PIXEL_STOCK(
        displayName = "Pixel/Stock Android",
        romLabel = "Stock Android",
        launcherPackages = setOf(
            "com.google.android.apps.nexuslauncher",
            "com.android.launcher3",
            "com.android.launcher"
        ),
        navigationTip = "Saf Android'de üst arama çubuğu ve alt gezinme sekmelerini kullan; sistem geri tuşunu yalnızca alt ekrandan dönmek için kullan."
    )
}

enum class AppCategory(
    val labelTr: String,
    val navigationHint: String
) {
    COMMERCE_FOOD(
        labelTr = "Sipariş/E-ticaret",
        navigationHint = "Arama ve sepet sekmelerini kullan; kullanıcı açıkça onaylamadan sipariş veya ödeme adımını asla onaylama."
    ),
    SOCIAL_MEDIA(
        labelTr = "Sosyal Medya",
        navigationHint = "Akış, arama ve profil sekmelerini kullan; kullanıcı istemedikçe beğeni, yorum veya paylaşım yapma."
    ),
    MESSAGING(
        labelTr = "Mesajlaşma/İletişim",
        navigationHint = "Sohbet listesinde geri tuşuna basma; uygulamadan çıkabilirsin. Mesajı yalnızca kullanıcı onayıyla gönder."
    ),
    FINANCE_BANKING(
        labelTr = "Banka/Finans",
        navigationHint = "Bankacılık ekranlarında transfer, ödeme veya onay kodunu kullanıcı açıkça onaylamadan asla işleme alma."
    ),
    NAVIGATION_TRAVEL(
        labelTr = "Ulaşım/Harita",
        navigationHint = "Hedefi arama çubuğuna yazıp önerilen sonucu seç; rota veya bilet onayını kullanıcıdan al."
    ),
    MEDIA_ENTERTAINMENT(
        labelTr = "Müzik/Video",
        navigationHint = "Arama ve oynatma kontrollerini alt/üst çubuktan kullan; tam ekran oynatıcıda önce dokunarak kontrolleri göster."
    ),
    EDUCATION(
        labelTr = "Eğitim",
        navigationHint = "Ders, sınav ve görev listelerini kaydırarak incele; form veya test gönderimini kullanıcı onayı olmadan tamamlama."
    ),
    GAMES(
        labelTr = "Oyun",
        navigationHint = "Oyun ekranları özel grafik ve yatay düzen kullanabilir; menü düğmeleri için görsel konumu dikkatle doğrula."
    ),
    PRODUCTIVITY_TOOLS(
        labelTr = "Araçlar/Üretkenlik",
        navigationHint = "Arama, ekle ve kaydet düğmelerini kullan; dosya veya not silmeden önce kullanıcıdan onay al."
    ),
    SYSTEM_SETTINGS(
        labelTr = "Sistem/Ayarlar",
        navigationHint = "İlgili ayarı arama kutusuyla bul; kritik sistem veya izin anahtarlarını değiştirmeden önce etiketini doğrula."
    ),
    GENERAL(
        labelTr = "Genel Uygulama",
        navigationHint = "Görünür başlık ve düğme etiketlerine göre ilerle; ana ekrana düşmemek için gereksiz geri tuşu kullanma."
    )
}

data class InstalledAppInfo(
    val packageName: String,
    val displayName: String,
    val foldedName: String,
    val category: AppCategory
)

object AppEcosystemKnowledge {

    // Raw android.content.pm.ApplicationInfo.CATEGORY_* integer constants (pure-JVM safe).
    private const val ANDROID_CATEGORY_GAME = 0
    private const val ANDROID_CATEGORY_AUDIO = 1
    private const val ANDROID_CATEGORY_VIDEO = 2
    private const val ANDROID_CATEGORY_IMAGE = 3
    private const val ANDROID_CATEGORY_SOCIAL = 4
    private const val ANDROID_CATEGORY_NEWS = 5
    private const val ANDROID_CATEGORY_MAPS = 6
    private const val ANDROID_CATEGORY_PRODUCTIVITY = 7
    private const val ANDROID_CATEGORY_ACCESSIBILITY = 8

    val ALL_ECOSYSTEM_LAUNCHER_PACKAGES: Set<String> =
        DeviceEcosystem.values().flatMapTo(LinkedHashSet()) { it.launcherPackages }

    private val APOSTROPHE_SUFFIX_REGEX = Regex(
        "['’](?:y?[ıiuüae]|n[ıiuüae]|nd[ae]n|nd[ae]|d[ae]n|t[ae]n|d[ae]|t[ae]|yl[ae])$",
        RegexOption.IGNORE_CASE
    )

    // Longest-first folded Turkish case suffixes stripped only when a stem of length >= 3 remains.
    private val FOLDED_TURKISH_SUFFIXES = listOf(
        "nden", "ndan",
        "den", "dan", "ten", "tan", "nde", "nda",
        "de", "da", "te", "ta", "ye", "ya", "yi", "yu", "ne", "na", "ni", "nu",
        "e", "a", "i", "u"
    )

    private val EXACT_PACKAGE_CATEGORIES: Map<String, AppCategory> = mapOf(
        // System & stores
        "com.android.settings" to AppCategory.SYSTEM_SETTINGS,
        "com.samsung.android.settings" to AppCategory.SYSTEM_SETTINGS,
        "com.android.vending" to AppCategory.SYSTEM_SETTINGS,
        "com.huawei.appmarket" to AppCategory.SYSTEM_SETTINGS,
        "com.sec.android.app.samsungapps" to AppCategory.SYSTEM_SETTINGS,
        "com.xiaomi.mipicks" to AppCategory.SYSTEM_SETTINGS,
        "com.oppo.market" to AppCategory.SYSTEM_SETTINGS,
        "com.heytap.market" to AppCategory.SYSTEM_SETTINGS,
        "com.miui.securitycenter" to AppCategory.SYSTEM_SETTINGS,
        "com.huawei.systemmanager" to AppCategory.SYSTEM_SETTINGS,
        "com.coloros.safecenter" to AppCategory.SYSTEM_SETTINGS,
        "com.oplus.safecenter" to AppCategory.SYSTEM_SETTINGS,
        "com.android.systemui" to AppCategory.SYSTEM_SETTINGS,
        "com.google.android.permissioncontroller" to AppCategory.SYSTEM_SETTINGS,
        "com.android.permissioncontroller" to AppCategory.SYSTEM_SETTINGS,
        "com.android.packageinstaller" to AppCategory.SYSTEM_SETTINGS,
        "com.google.android.packageinstaller" to AppCategory.SYSTEM_SETTINGS,

        // Commerce & food
        "com.inovel.app.yemeksepeti" to AppCategory.COMMERCE_FOOD,
        "com.getir" to AppCategory.COMMERCE_FOOD,
        "trendyol.com" to AppCategory.COMMERCE_FOOD,
        "com.trendyol" to AppCategory.COMMERCE_FOOD,
        "com.pozitron.hepsiburada" to AppCategory.COMMERCE_FOOD,
        "com.inomera.sm" to AppCategory.COMMERCE_FOOD,
        "com.migros.app" to AppCategory.COMMERCE_FOOD,
        "com.amazon.mshop.android.shopping" to AppCategory.COMMERCE_FOOD,
        "com.amazon.venezia" to AppCategory.COMMERCE_FOOD,
        "com.sahibinden" to AppCategory.COMMERCE_FOOD,
        "com.dolap.android" to AppCategory.COMMERCE_FOOD,
        "com.dmall.mfandroid" to AppCategory.COMMERCE_FOOD,
        "com.ciceksepeti.ciceksepeti" to AppCategory.COMMERCE_FOOD,
        "com.carrefoursa.ecommerce" to AppCategory.COMMERCE_FOOD,
        "com.a101.android" to AppCategory.COMMERCE_FOOD,
        "tr.com.a101" to AppCategory.COMMERCE_FOOD,
        "com.bim.birlesikmagazalar" to AppCategory.COMMERCE_FOOD,
        "com.sokmarket.cepsok" to AppCategory.COMMERCE_FOOD,
        "com.ceptesok" to AppCategory.COMMERCE_FOOD,
        "com.ubercab.eats" to AppCategory.COMMERCE_FOOD,

        // Messaging & communication (checked ahead of SOCIAL_MEDIA / Android CATEGORY_SOCIAL)
        "com.whatsapp" to AppCategory.MESSAGING,
        "com.whatsapp.w4b" to AppCategory.MESSAGING,
        "org.telegram.messenger" to AppCategory.MESSAGING,
        "org.telegram.plus" to AppCategory.MESSAGING,
        "com.discord" to AppCategory.MESSAGING,
        "com.facebook.orca" to AppCategory.MESSAGING,
        "com.facebook.mlite" to AppCategory.MESSAGING,
        "org.thoughtcrime.securesms" to AppCategory.MESSAGING,
        "com.viber.voip" to AppCategory.MESSAGING,
        "com.skype.raider" to AppCategory.MESSAGING,
        "com.turkcell.bip" to AppCategory.MESSAGING,
        "us.zoom.videomeetings" to AppCategory.MESSAGING,
        "com.microsoft.teams" to AppCategory.MESSAGING,
        "com.slack" to AppCategory.MESSAGING,
        "com.google.android.apps.messaging" to AppCategory.MESSAGING,
        "com.samsung.android.messaging" to AppCategory.MESSAGING,
        "com.android.mms" to AppCategory.MESSAGING,
        "com.xiaomi.mms" to AppCategory.MESSAGING,
        "com.huawei.message" to AppCategory.MESSAGING,
        "com.coloros.mms" to AppCategory.MESSAGING,
        "com.google.android.gm" to AppCategory.MESSAGING,
        "com.microsoft.office.outlook" to AppCategory.MESSAGING,
        "com.yahoo.mobile.client.android.mail" to AppCategory.MESSAGING,
        "ch.protonmail.android" to AppCategory.MESSAGING,
        "ru.yandex.mail" to AppCategory.MESSAGING,
        "com.samsung.android.email.provider" to AppCategory.MESSAGING,
        "com.samsung.android.dialer" to AppCategory.MESSAGING,
        "com.google.android.dialer" to AppCategory.MESSAGING,
        "com.android.dialer" to AppCategory.MESSAGING,
        "com.android.phone" to AppCategory.MESSAGING,
        "com.android.incallui" to AppCategory.MESSAGING,
        "com.android.server.telecom" to AppCategory.MESSAGING,
        "com.samsung.android.app.contacts" to AppCategory.MESSAGING,
        "com.google.android.contacts" to AppCategory.MESSAGING,
        "com.android.contacts" to AppCategory.MESSAGING,
        "com.huawei.contacts" to AppCategory.MESSAGING,

        // Social media
        "com.instagram.android" to AppCategory.SOCIAL_MEDIA,
        "com.instagram.lite" to AppCategory.SOCIAL_MEDIA,
        "com.instagram.barcelona" to AppCategory.SOCIAL_MEDIA,
        "com.zhiliaoapp.musically" to AppCategory.SOCIAL_MEDIA,
        "com.zhiliaoapp.musically.go" to AppCategory.SOCIAL_MEDIA,
        "com.ss.android.ugc.trill" to AppCategory.SOCIAL_MEDIA,
        "com.twitter.android" to AppCategory.SOCIAL_MEDIA,
        "com.twitter.android.lite" to AppCategory.SOCIAL_MEDIA,
        "com.snapchat.android" to AppCategory.SOCIAL_MEDIA,
        "com.facebook.katana" to AppCategory.SOCIAL_MEDIA,
        "com.facebook.lite" to AppCategory.SOCIAL_MEDIA,
        "com.reddit.frontpage" to AppCategory.SOCIAL_MEDIA,
        "com.pinterest" to AppCategory.SOCIAL_MEDIA,
        "com.google.android.youtube" to AppCategory.SOCIAL_MEDIA,
        "com.linkedin.android" to AppCategory.SOCIAL_MEDIA,

        // Finance, banking & e-Devlet
        "com.ziraat.ziraatmobil" to AppCategory.FINANCE_BANKING,
        "com.garanti.cepsubesi" to AppCategory.FINANCE_BANKING,
        "com.pozitiftech.iscep" to AppCategory.FINANCE_BANKING,
        "com.softtech.isbankasi" to AppCategory.FINANCE_BANKING,
        "com.isbank.maximum" to AppCategory.FINANCE_BANKING,
        "com.akbank.android.apps.akbank_direkt" to AppCategory.FINANCE_BANKING,
        "com.ykb.android" to AppCategory.FINANCE_BANKING,
        "com.finansbank.mobile.cepsube" to AppCategory.FINANCE_BANKING,
        "com.finansbank.enpara" to AppCategory.FINANCE_BANKING,
        "com.vakifbank.mobile" to AppCategory.FINANCE_BANKING,
        "com.tmobtech.halkbank" to AppCategory.FINANCE_BANKING,
        "com.denizbank.mobildeniz" to AppCategory.FINANCE_BANKING,
        "com.kuveytturk.mobil" to AppCategory.FINANCE_BANKING,
        "com.mobillium.papara" to AppCategory.FINANCE_BANKING,
        "com.akode.tosla" to AppCategory.FINANCE_BANKING,
        "com.isbank.nays" to AppCategory.FINANCE_BANKING,
        "com.softtech.nays" to AppCategory.FINANCE_BANKING,
        "com.ingbanktr.ingmobil" to AppCategory.FINANCE_BANKING,
        "tr.gov.turkiye.edevlet.kapisi" to AppCategory.FINANCE_BANKING,

        // Education
        "tr.gov.meb.eokul" to AppCategory.EDUCATION,
        "tr.gov.eba.hesap" to AppCategory.EDUCATION,
        "com.duolingo" to AppCategory.EDUCATION,
        "com.udemy.android" to AppCategory.EDUCATION,
        "org.coursera.android" to AppCategory.EDUCATION,
        "org.khanacademy.android" to AppCategory.EDUCATION,
        "com.google.android.apps.classroom" to AppCategory.EDUCATION,

        // Navigation & travel
        "com.google.android.apps.maps" to AppCategory.NAVIGATION_TRAVEL,
        "com.huawei.maps.app" to AppCategory.NAVIGATION_TRAVEL,
        "ru.yandex.yandexmaps" to AppCategory.NAVIGATION_TRAVEL,
        "ru.yandex.yandexnavi" to AppCategory.NAVIGATION_TRAVEL,
        "ru.yandex.taxi" to AppCategory.NAVIGATION_TRAVEL,
        "com.waze" to AppCategory.NAVIGATION_TRAVEL,
        "com.ubercab" to AppCategory.NAVIGATION_TRAVEL,
        "com.bitaksi.musteri" to AppCategory.NAVIGATION_TRAVEL,
        "com.martitech.marti" to AppCategory.NAVIGATION_TRAVEL,
        "com.garentamoov" to AppCategory.NAVIGATION_TRAVEL,
        "com.turkishairlines.mobile" to AppCategory.NAVIGATION_TRAVEL,
        "com.pozitron.pegasus" to AppCategory.NAVIGATION_TRAVEL,
        "com.obilet.androidside" to AppCategory.NAVIGATION_TRAVEL,
        "com.tranzmate" to AppCategory.NAVIGATION_TRAVEL,
        "com.booking" to AppCategory.NAVIGATION_TRAVEL,
        "com.airbnb.android" to AppCategory.NAVIGATION_TRAVEL,

        // Media & entertainment
        "com.spotify.music" to AppCategory.MEDIA_ENTERTAINMENT,
        "com.netflix.mediaclient" to AppCategory.MEDIA_ENTERTAINMENT,
        "com.disney.disneyplus" to AppCategory.MEDIA_ENTERTAINMENT,
        "com.blutv.android" to AppCategory.MEDIA_ENTERTAINMENT,
        "com.exxen.android" to AppCategory.MEDIA_ENTERTAINMENT,
        "tv.twitch.android.app" to AppCategory.MEDIA_ENTERTAINMENT,
        "com.google.android.apps.youtube.music" to AppCategory.MEDIA_ENTERTAINMENT,
        "com.amazon.avod.thirdpartyclient" to AppCategory.MEDIA_ENTERTAINMENT,
        "com.amazon.mp3" to AppCategory.MEDIA_ENTERTAINMENT,
        "com.apple.android.music" to AppCategory.MEDIA_ENTERTAINMENT,
        "deezer.android.app" to AppCategory.MEDIA_ENTERTAINMENT,
        "com.soundcloud.android" to AppCategory.MEDIA_ENTERTAINMENT,
        "com.gain.mobile" to AppCategory.MEDIA_ENTERTAINMENT,
        "org.videolan.vlc" to AppCategory.MEDIA_ENTERTAINMENT,
        "com.shazam.android" to AppCategory.MEDIA_ENTERTAINMENT,

        // Productivity & tools
        "com.sec.android.app.myfiles" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.google.android.apps.nbu.files" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.android.documentsui" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.mi.android.globalfileexplorer" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.huawei.filemanager" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.coloros.filemanager" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.samsung.android.app.notes" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.google.android.keep" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.miui.notes" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.huawei.notepad" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.coloros.note" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.sec.android.app.popupcalculator" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.google.android.calculator" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.miui.calculator" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.huawei.calculator" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.coloros.calculator" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.android.calculator2" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.samsung.android.calendar" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.google.android.calendar" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.android.calendar" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.huawei.calendar" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.sec.android.app.camera" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.android.camera" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.android.camera2" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.google.android.googlecamera" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.huawei.camera" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.oplus.camera" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.oppo.camera" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.sec.android.gallery3d" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.google.android.apps.photos" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.miui.gallery" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.huawei.photos" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.coloros.gallery3d" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.oneplus.gallery" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.sec.android.app.clockpackage" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.google.android.deskclock" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.android.deskclock" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.huawei.deskclock" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.coloros.alarmclock" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.android.chrome" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.sec.android.app.sbrowser" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.huawei.browser" to AppCategory.PRODUCTIVITY_TOOLS,
        "org.mozilla.firefox" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.microsoft.emmx" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.opera.browser" to AppCategory.PRODUCTIVITY_TOOLS,
        "com.brave.browser" to AppCategory.PRODUCTIVITY_TOOLS
    )

    private val DEFAULT_APP_ALIASES: Map<String, List<String>> = mapOf(
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "whatsapp business" to listOf("com.whatsapp.w4b"),
        "wp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "instagram" to listOf("com.instagram.android", "com.instagram.lite"),
        "insta" to listOf("com.instagram.android", "com.instagram.lite"),
        "youtube" to listOf("com.google.android.youtube"),
        "yt" to listOf("com.google.android.youtube"),
        "youtube music" to listOf("com.google.android.apps.youtube.music"),
        "youtube muzik" to listOf("com.google.android.apps.youtube.music"),
        "yt music" to listOf("com.google.android.apps.youtube.music"),
        "yt muzik" to listOf("com.google.android.apps.youtube.music"),
        "ytmusic" to listOf("com.google.android.apps.youtube.music"),
        "spotify" to listOf("com.spotify.music"),
        "spoti" to listOf("com.spotify.music"),
        "tiktok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        "tik tok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        "twitter" to listOf("com.twitter.android"),
        "x" to listOf("com.twitter.android"),
        "snapchat" to listOf("com.snapchat.android"),
        "threads" to listOf("com.instagram.barcelona"),
        "facebook" to listOf("com.facebook.katana", "com.facebook.lite"),
        "reddit" to listOf("com.reddit.frontpage"),
        "pinterest" to listOf("com.pinterest"),
        "linkedin" to listOf("com.linkedin.android"),
        "telegram" to listOf("org.telegram.messenger"),
        "discord" to listOf("com.discord"),
        "messenger" to listOf("com.facebook.orca", "com.facebook.mlite"),
        "signal" to listOf("org.thoughtcrime.securesms"),
        "gmail" to listOf("com.google.android.gm"),
        "mail" to listOf("com.google.android.gm", "com.microsoft.office.outlook"),
        "e posta" to listOf("com.google.android.gm", "com.microsoft.office.outlook"),
        "eposta" to listOf("com.google.android.gm", "com.microsoft.office.outlook"),
        "outlook" to listOf("com.microsoft.office.outlook"),
        "mesajlar" to listOf("com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms"),
        "sms" to listOf("com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms"),
        "telefon" to listOf("com.samsung.android.dialer", "com.google.android.dialer", "com.android.dialer"),
        "rehber" to listOf("com.samsung.android.app.contacts", "com.google.android.contacts", "com.android.contacts"),
        "kisiler" to listOf("com.samsung.android.app.contacts", "com.google.android.contacts", "com.android.contacts"),
        "chrome" to listOf("com.android.chrome"),
        "ayarlar" to listOf("com.android.settings", "com.samsung.android.settings"),
        "play store" to listOf("com.android.vending"),
        "playstore" to listOf("com.android.vending"),
        "appgallery" to listOf("com.huawei.appmarket"),
        "app gallery" to listOf("com.huawei.appmarket"),
        "haritalar" to listOf("com.google.android.apps.maps", "com.huawei.maps.app"),
        "google haritalar" to listOf("com.google.android.apps.maps"),
        "google maps" to listOf("com.google.android.apps.maps"),
        "maps" to listOf("com.google.android.apps.maps"),
        "kamera" to listOf("com.sec.android.app.camera", "com.android.camera", "com.android.camera2", "com.google.android.GoogleCamera", "com.huawei.camera", "com.oplus.camera"),
        "galeri" to listOf("com.sec.android.gallery3d", "com.google.android.apps.photos", "com.miui.gallery", "com.huawei.photos"),
        "fotograflar" to listOf("com.google.android.apps.photos", "com.sec.android.gallery3d"),
        "dosyalar" to listOf("com.sec.android.app.myfiles", "com.google.android.apps.nbu.files", "com.android.documentsui"),
        "takvim" to listOf("com.samsung.android.calendar", "com.google.android.calendar", "com.android.calendar"),
        "hesap makinesi" to listOf("com.sec.android.app.popupcalculator", "com.google.android.calculator", "com.miui.calculator"),
        "saat" to listOf("com.sec.android.app.clockpackage", "com.google.android.deskclock", "com.android.deskclock"),
        "alarm" to listOf("com.sec.android.app.clockpackage", "com.google.android.deskclock", "com.android.deskclock"),
        "notlar" to listOf("com.samsung.android.app.notes", "com.google.android.keep", "com.miui.notes"),
        "not" to listOf("com.samsung.android.app.notes", "com.google.android.keep", "com.miui.notes"),
        "yemeksepeti" to listOf("com.inovel.app.yemeksepeti"),
        "yemek sepeti" to listOf("com.inovel.app.yemeksepeti"),
        "getir" to listOf("com.getir"),
        "trendyol" to listOf("trendyol.com", "com.trendyol"),
        "hepsiburada" to listOf("com.pozitron.hepsiburada"),
        "migros" to listOf("com.inomera.sm", "com.migros.app"),
        "amazon" to listOf("com.amazon.mShop.android.shopping"),
        "sahibinden" to listOf("com.sahibinden"),
        "dolap" to listOf("com.dolap.android"),
        "n11" to listOf("com.dmall.mfandroid"),
        "ciceksepeti" to listOf("com.ciceksepeti.ciceksepeti"),
        "cicek sepeti" to listOf("com.ciceksepeti.ciceksepeti"),
        "carrefoursa" to listOf("com.carrefoursa.ecommerce"),
        "a101" to listOf("com.a101.android", "tr.com.a101"),
        "bim" to listOf("com.bim.birlesikmagazalar"),
        "sok" to listOf("com.sokmarket.cepsok", "com.ceptesok"),
        "ceptesok" to listOf("com.sokmarket.cepsok", "com.ceptesok"),
        "netflix" to listOf("com.netflix.mediaclient"),
        "disney" to listOf("com.disney.disneyplus"),
        "disney plus" to listOf("com.disney.disneyplus"),
        "blutv" to listOf("com.blutv.android"),
        "exxen" to listOf("com.exxen.android"),
        "twitch" to listOf("tv.twitch.android.app"),
        "e devlet" to listOf("tr.gov.turkiye.edevlet.kapisi"),
        "edevlet" to listOf("tr.gov.turkiye.edevlet.kapisi"),
        "e okul" to listOf("tr.gov.meb.eokul"),
        "eokul" to listOf("tr.gov.meb.eokul"),
        "eba" to listOf("tr.gov.eba.hesap"),
        "duolingo" to listOf("com.duolingo"),
        "udemy" to listOf("com.udemy.android"),
        "ziraat" to listOf("com.ziraat.ziraatmobil"),
        "garanti" to listOf("com.garanti.cepsubesi"),
        "isbank" to listOf("com.pozitiftech.iscep", "com.softtech.isbankasi", "com.isbank.maximum"),
        "iscep" to listOf("com.pozitiftech.iscep", "com.softtech.isbankasi"),
        "maximum" to listOf("com.isbank.maximum"),
        "akbank" to listOf("com.akbank.android.apps.akbank_direkt"),
        "yapikredi" to listOf("com.ykb.android"),
        "yapi kredi" to listOf("com.ykb.android"),
        "qnb" to listOf("com.finansbank.mobile.cepsube"),
        "finansbank" to listOf("com.finansbank.mobile.cepsube"),
        "enpara" to listOf("com.finansbank.enpara"),
        "vakifbank" to listOf("com.vakifbank.mobile"),
        "halkbank" to listOf("com.tmobtech.halkbank"),
        "denizbank" to listOf("com.denizbank.mobildeniz"),
        "kuveytturk" to listOf("com.kuveytturk.mobil"),
        "kuveyt turk" to listOf("com.kuveytturk.mobil"),
        "papara" to listOf("com.mobillium.papara"),
        "tosla" to listOf("com.akode.tosla"),
        "nays" to listOf("com.isbank.nays", "com.softtech.nays"),
        "bitaksi" to listOf("com.bitaksi.musteri"),
        "marti" to listOf("com.martitech.marti"),
        "moov" to listOf("com.garentamoov"),
        "uber" to listOf("com.ubercab"),
        "thy" to listOf("com.turkishairlines.mobile"),
        "pegasus" to listOf("com.pozitron.pegasus"),
        "obilet" to listOf("com.obilet.androidside")
    )

    // Heuristic keyword sets (folded lowercase ASCII tokens / substrings).
    private val SYSTEM_SUBSTRINGS = listOf(
        "appgallery", "samsungapps", "permissioncontroller", "packageinstaller",
        "securitycenter", "systemmanager", "safecenter", "systemui", "mipicks",
        "playstore", "galaxystore", "appmarket"
    )
    private val SYSTEM_PHRASES = listOf(
        "ayarlar", "settings", "play store", "app gallery", "galaxy store",
        "cihaz bakimi", "sistem ayarlari", "izin yoneticisi"
    )

    private val FINANCE_SUBSTRINGS = listOf(
        "ziraat", "garanti", "iscep", "isbank", "isbankasi", "akbank", "yapikredi",
        "finansbank", "enpara", "vakifbank", "halkbank", "denizbank", "mobildeniz",
        "kuveytturk", "papara", "tosla", "cepteteb", "ingmobil", "albaraka",
        "turkiyefinans", "paycell", "bkmexpress", "fastpay", "binance", "edevlet",
        "cepsube", "mobilbank", "banking", "bankacilik", "wallet", "cuzdan",
        "kripto", "crypto", "borsa", "finans", "finance"
    )
    private val FINANCE_TOKENS = setOf(
        "bank", "banka", "qnb", "nays", "teb", "ing", "midas", "maximum", "param",
        "odeme", "bist", "kredi", "kart", "sigorta"
    )
    private val FINANCE_PHRASES = listOf(
        "e devlet", "yapi kredi", "kuveyt turk", "is bankasi", "garanti bbva",
        "halk bank", "vakif bank", "maximum mobil", "turkiye finans"
    )

    private val COMMERCE_SUBSTRINGS = listOf(
        "yemeksepeti", "hepsiburada", "trendyol", "sahibinden", "ciceksepeti",
        "carrefoursa", "carrefour", "migros", "ceptesok", "cepsok", "sokmarket",
        "birlesikmagazalar", "pazarama", "pttavm", "morhipo", "gardrops", "letgo",
        "lcwaikiki", "decathlon", "starbucks", "tiklagelsin", "burgerking",
        "dominos", "mcdonalds", "ubereats", "istegelsin", "banabi", "boyner",
        "gratis", "watsons", "rossmann", "amazon", "ecommerce", "alisveris",
        "shopping", "siparis", "market", "grocery", "yemek", "restaurant", "restoran"
    )
    private val COMMERCE_TOKENS = setOf(
        "getir", "dolap", "n11", "a101", "bim", "sok", "lcw", "ikea", "zara", "sepet", "kargo"
    )
    private val COMMERCE_PHRASES = listOf(
        "yemek sepeti", "hepsi burada", "cicek sepeti", "sok market", "bim market",
        "a101 kapida", "a101 ekstra", "migros hemen", "trendyol go", "trendyol yemek"
    )

    private val MESSAGING_SUBSTRINGS = listOf(
        "whatsapp", "telegram", "discord", "messenger", "securesms", "viber",
        "skype", "messaging", "outlook", "protonmail", "gmail", "eposta",
        "email", "dialer", "contacts", "rehber", "kisiler", "mesaj", "sohbet",
        "telecom", "incallui"
    )
    private val MESSAGING_TOKENS = setOf(
        "sms", "mms", "mail", "wp", "signal", "bip", "zoom", "teams", "slack",
        "telefon", "phone", "chat"
    )
    private val MESSAGING_PHRASES = listOf("e posta")

    private val SOCIAL_SUBSTRINGS = listOf(
        "instagram", "tiktok", "musically", "twitter", "snapchat",
        "threads", "facebook", "reddit", "pinterest", "youtube", "linkedin",
        "tumblr", "mastodon", "bluesky", "bereal", "kwai"
    )
    private val SOCIAL_TOKENS = setOf("insta", "social", "sosyal")
    private val SOCIAL_PHRASES = listOf("tik tok", "sosyal medya")

    private val EDUCATION_SUBSTRINGS = listOf(
        "eokul", "duolingo", "udemy", "coursera", "khanacademy", "classroom",
        "quizlet", "photomath", "kunduz", "tonguc", "busuu", "cambly", "babbel",
        "memrise", "brilliant", "tureng", "egitim", "education", "sozluk", "academy"
    )
    private val EDUCATION_TOKENS = setOf("eba", "meb", "osym", "ders", "sinav", "okul", "edx")
    private val EDUCATION_PHRASES = listOf("e okul", "doping hafiza", "khan academy", "egitim bilisim")

    private val NAVIGATION_SUBSTRINGS = listOf(
        "yandexmaps", "yandexnavi", "bitaksi", "martitech", "garentamoov",
        "turkishairlines", "obilet", "enuygun", "biletall", "tranzmate", "moovit",
        "citymapper", "booking", "airbnb", "trivago", "skyscanner", "tripadvisor",
        "flightradar", "istanbulkart", "izmirimkart", "ankarakart", "tiktak",
        "getirarac", "anadolujet", "sunexpress", "harita", "navigasyon", "navigation",
        "ulasim", "seyahat", "travel", "bilet", "ucus"
    )
    private val NAVIGATION_TOKENS = setOf(
        "maps", "map", "yandex", "waze", "uber", "marti", "moov", "binbin", "thy",
        "pegasus", "ajet", "tcdd", "turna", "otelz", "taksi", "taxi", "rota", "metro",
        "otobus"
    )
    private val NAVIGATION_PHRASES = listOf(
        "google maps", "petal maps", "bi taksi", "turk hava yollari", "turkish airlines"
    )

    private val MEDIA_SUBSTRINGS = listOf(
        "youtubemusic", "ytmusic", "spotify", "netflix", "disneyplus", "disney",
        "blutv", "exxen", "twitch", "soundcloud", "deezer", "shazam", "puhutv",
        "beinconnect", "tvplus", "karnaval", "podcast", "videolan", "mxtech",
        "primevideo", "muzik", "music", "video", "radio", "radyo", "sinema"
    )
    private val MEDIA_TOKENS = setOf(
        "spoti", "gain", "mubi", "fizy", "muud", "tabii", "vlc", "tod", "kick", "hbo"
    )
    private val MEDIA_PHRASES = listOf(
        "youtube music", "youtube muzik", "yt music", "yt muzik", "blu tv",
        "prime video", "amazon music", "apple music", "disney plus"
    )

    private val PRODUCTIVITY_SUBSTRINGS = listOf(
        "myfiles", "filemanager", "fileexplorer", "documentsui", "dosyalar",
        "notepad", "popupcalculator", "calculator", "hesapmakinesi", "calendar",
        "takvim", "googlecamera", "camera", "kamera", "gallery", "galeri",
        "fotograflar", "deskclock", "clockpackage", "alarmclock", "chrome",
        "sbrowser", "firefox", "browser", "tarayici", "evernote", "onenote",
        "notion", "dropbox", "onedrive", "acrobat", "camscanner", "translate",
        "ceviri", "recorder", "weather", "compass", "pusula", "powerpoint"
    )
    private val PRODUCTIVITY_TOKENS = setOf(
        "files", "dosya", "notes", "note", "notlar", "not", "keep", "photos",
        "clock", "saat", "alarm", "opera", "brave", "edge", "pdf", "word",
        "excel", "docs", "sheets", "slides", "drive", "wps", "qr", "chatgpt",
        "gemini", "claude"
    )
    private val PRODUCTIVITY_PHRASES = listOf(
        "hesap makinesi", "ses kaydedici", "hava durumu", "dosya yoneticisi"
    )

    private val GAMES_SUBSTRINGS = listOf(
        "supercell", "clashofclans", "clashroyale", "brawlstars", "minecraft",
        "mojang", "candycrush", "subwaysurf", "kiloo", "garena", "freefire",
        "callofduty", "valorant", "riotgames", "leagueoflegends", "wildrift",
        "efootball", "konami", "dreamleague", "genshin", "mihoyo", "hoyoverse",
        "amongus", "innersloth", "stumbleguys", "zynga", "dreamgames",
        "royalmatch", "toonblast", "gameloft", "epicgames"
    )
    private val GAMES_TOKENS = setOf(
        "game", "games", "oyun", "oyunlar", "pubg", "roblox", "fifa", "chess",
        "satranc", "okey", "tavla", "batak", "pisti", "steam"
    )

    fun detectDeviceEcosystem(
        manufacturer: String,
        brand: String,
        model: String = "",
        romDisplay: String = ""
    ): DeviceEcosystem {
        val vendorFolded = TurkishText.foldTrWords("$manufacturer $brand $model")
        val vendorTokens = vendorFolded.split(" ").filter { it.isNotEmpty() }.toSet()
        val romFolded = TurkishText.foldTrWords(romDisplay)

        detectEcosystemFromText(vendorFolded, vendorTokens)?.let { return it }
        detectEcosystemFromText(romFolded, romFolded.split(" ").filter { it.isNotEmpty() }.toSet())?.let { return it }
        return DeviceEcosystem.PIXEL_STOCK
    }

    private fun detectEcosystemFromText(folded: String, tokens: Set<String>): DeviceEcosystem? {
        if (folded.isEmpty()) return null
        return when {
            "samsung" in tokens || "galaxy" in tokens || folded.contains("one ui") || folded.contains("oneui") ->
                DeviceEcosystem.SAMSUNG_ONE_UI
            "huawei" in tokens || "honor" in tokens || "hihonor" in tokens ||
                folded.contains("emui") || folded.contains("harmonyos") || folded.contains("harmony os") ||
                folded.contains("magicos") || folded.contains("magic ui") ->
                DeviceEcosystem.HUAWEI_EMUI_HARMONY
            "xiaomi" in tokens || "redmi" in tokens || "poco" in tokens || "mi" in tokens ||
                "blackshark" in tokens || folded.contains("miui") ||
                folded.contains("hyperos") || folded.contains("hyper os") ->
                DeviceEcosystem.XIAOMI_MIUI_HYPEROS
            "oppo" in tokens || "realme" in tokens || "oneplus" in tokens || "oplus" in tokens ||
                folded.contains("one plus") || folded.contains("coloros") || folded.contains("color os") ||
                folded.contains("oxygenos") || folded.contains("oxygen os") ||
                folded.contains("realmeui") || folded.contains("realme ui") ->
                DeviceEcosystem.OPPO_REALME_COLOROS
            "vivo" in tokens || "iqoo" in tokens || "bbk" in tokens ||
                folded.contains("funtouch") || folded.contains("originos") || folded.contains("origin os") ->
                DeviceEcosystem.VIVO_FUNTOUCH
            else -> null
        }
    }

    fun detectCurrentDeviceEcosystem(): DeviceEcosystem {
        return detectDeviceEcosystem(
            manufacturer = safeBuildField { Build.MANUFACTURER },
            brand = safeBuildField { Build.BRAND },
            model = safeBuildField { Build.MODEL },
            romDisplay = safeBuildField { Build.DISPLAY }
        )
    }

    private inline fun safeBuildField(reader: () -> String?): String {
        return try {
            reader()?.trim().orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    fun classifyApp(
        packageName: String,
        displayName: String = "",
        androidCategory: Int = -1
    ): AppCategory {
        val pkgLower = packageName.trim().lowercase(Locale.ROOT)
        if (pkgLower in ALL_ECOSYSTEM_LAUNCHER_PACKAGES) return AppCategory.SYSTEM_SETTINGS
        EXACT_PACKAGE_CATEGORIES[pkgLower]?.let { return it }

        val pkgCompact = TurkishText.foldTrCompact(pkgLower)
        val nameFolded = TurkishText.foldTrWords(displayName)
        val nameCompact = TurkishText.foldTrCompact(nameFolded)
        val pkgTokens = pkgLower.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.toSet()
        val nameTokens = nameFolded.split(" ").filter { it.isNotEmpty() }.toSet()
        val allTokens = pkgTokens + nameTokens

        // Check curated Turkish/global package & name heuristics in specificity order.
        if (matchesCategory(pkgCompact, nameFolded, nameCompact, allTokens, SYSTEM_SUBSTRINGS, emptySet(), SYSTEM_PHRASES)) {
            return AppCategory.SYSTEM_SETTINGS
        }
        if (matchesCategory(pkgCompact, nameFolded, nameCompact, allTokens, FINANCE_SUBSTRINGS, FINANCE_TOKENS, FINANCE_PHRASES)) {
            return AppCategory.FINANCE_BANKING
        }
        if (MEDIA_PHRASES.any { phrase -> nameFolded.contains(phrase) }) {
            return AppCategory.MEDIA_ENTERTAINMENT
        }
        if (matchesCategory(pkgCompact, nameFolded, nameCompact, allTokens, COMMERCE_SUBSTRINGS, COMMERCE_TOKENS, COMMERCE_PHRASES)) {
            return AppCategory.COMMERCE_FOOD
        }
        if (matchesCategory(pkgCompact, nameFolded, nameCompact, allTokens, MESSAGING_SUBSTRINGS, MESSAGING_TOKENS, MESSAGING_PHRASES)) {
            return AppCategory.MESSAGING
        }
        if (matchesCategory(pkgCompact, nameFolded, nameCompact, allTokens, MEDIA_SUBSTRINGS, MEDIA_TOKENS, emptyList())) {
            return AppCategory.MEDIA_ENTERTAINMENT
        }
        if (matchesCategory(pkgCompact, nameFolded, nameCompact, allTokens, SOCIAL_SUBSTRINGS, SOCIAL_TOKENS, SOCIAL_PHRASES) ||
            nameFolded == "x"
        ) {
            return AppCategory.SOCIAL_MEDIA
        }
        if (matchesCategory(pkgCompact, nameFolded, nameCompact, allTokens, EDUCATION_SUBSTRINGS, EDUCATION_TOKENS, EDUCATION_PHRASES)) {
            return AppCategory.EDUCATION
        }
        if (matchesCategory(pkgCompact, nameFolded, nameCompact, allTokens, NAVIGATION_SUBSTRINGS, NAVIGATION_TOKENS, NAVIGATION_PHRASES)) {
            return AppCategory.NAVIGATION_TRAVEL
        }
        if (matchesCategory(pkgCompact, nameFolded, nameCompact, allTokens, PRODUCTIVITY_SUBSTRINGS, PRODUCTIVITY_TOKENS, PRODUCTIVITY_PHRASES)) {
            return AppCategory.PRODUCTIVITY_TOOLS
        }
        if (matchesCategory(pkgCompact, nameFolded, nameCompact, allTokens, GAMES_SUBSTRINGS, GAMES_TOKENS, emptyList())) {
            return AppCategory.GAMES
        }

        // Pure-JVM fallback using raw ApplicationInfo.category integer constants.
        return when (androidCategory) {
            ANDROID_CATEGORY_GAME -> AppCategory.GAMES
            ANDROID_CATEGORY_AUDIO, ANDROID_CATEGORY_VIDEO -> AppCategory.MEDIA_ENTERTAINMENT
            ANDROID_CATEGORY_IMAGE -> AppCategory.PRODUCTIVITY_TOOLS
            ANDROID_CATEGORY_SOCIAL -> AppCategory.SOCIAL_MEDIA
            ANDROID_CATEGORY_NEWS -> AppCategory.GENERAL
            ANDROID_CATEGORY_MAPS -> AppCategory.NAVIGATION_TRAVEL
            ANDROID_CATEGORY_PRODUCTIVITY -> AppCategory.PRODUCTIVITY_TOOLS
            ANDROID_CATEGORY_ACCESSIBILITY -> AppCategory.SYSTEM_SETTINGS
            else -> AppCategory.GENERAL
        }
    }

    private fun matchesCategory(
        pkgCompact: String,
        nameFolded: String,
        nameCompact: String,
        allTokens: Set<String>,
        substrings: List<String>,
        tokens: Set<String>,
        phrases: List<String>
    ): Boolean {
        if (phrases.any { phrase -> nameFolded.contains(phrase) }) return true
        if (tokens.any { tok -> tok in allTokens }) return true
        return substrings.any { sub -> pkgCompact.contains(sub) || nameCompact.contains(sub) }
    }

    fun scanInstalledApps(pm: PackageManager): List<InstalledAppInfo> {
        return try {
            val mainIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(mainIntent, 0)
            val seenPackages = HashSet<String>()
            val result = ArrayList<InstalledAppInfo>(resolved.size)
            for (ri in resolved) {
                val activityInfo = ri.activityInfo ?: continue
                val pkg = activityInfo.packageName?.trim().orEmpty()
                if (pkg.isEmpty() || !seenPackages.add(pkg.lowercase(Locale.ROOT))) continue

                val rawLabel = try {
                    ri.loadLabel(pm)?.toString()?.trim().orEmpty()
                } catch (_: Throwable) {
                    ""
                }.ifEmpty {
                    try {
                        activityInfo.applicationInfo?.loadLabel(pm)?.toString()?.trim().orEmpty()
                    } catch (_: Throwable) {
                        ""
                    }
                }.ifEmpty {
                    pkg.substringAfterLast('.').ifBlank { pkg }
                }

                val folded = TurkishText.foldTrWords(rawLabel)
                if (folded.isEmpty()) continue

                val androidCategory = try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        activityInfo.applicationInfo?.category ?: -1
                    } else {
                        -1
                    }
                } catch (_: Throwable) {
                    -1
                }

                val category = classifyApp(pkg, rawLabel, androidCategory)
                result.add(
                    InstalledAppInfo(
                        packageName = pkg,
                        displayName = rawLabel,
                        foldedName = folded,
                        category = category
                    )
                )
            }
            result
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun resolveCategoryForPackage(
        pm: PackageManager?,
        pkg: String,
        displayName: String = "",
        installedApps: List<InstalledAppInfo> = emptyList()
    ): AppCategory {
        val cleanPkg = pkg.trim()
        if (cleanPkg.isEmpty()) return AppCategory.GENERAL

        val matched = installedApps.firstOrNull { it.packageName.equals(cleanPkg, ignoreCase = true) }
        if (matched != null && matched.category != AppCategory.GENERAL) {
            return matched.category
        }

        var resolvedLabel = displayName.trim().ifEmpty { matched?.displayName.orEmpty() }
        var androidCategory = -1
        if (pm != null) {
            try {
                val info = pm.getApplicationInfo(cleanPkg, 0)
                if (resolvedLabel.isEmpty()) {
                    resolvedLabel = try {
                        pm.getApplicationLabel(info)?.toString()?.trim().orEmpty()
                    } catch (_: Throwable) {
                        ""
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    androidCategory = info.category
                }
            } catch (_: Throwable) {
                // Fall back to heuristic classification without PackageManager metadata.
            }
        }
        return classifyApp(cleanPkg, resolvedLabel, androidCategory)
    }

    fun findBestMatchingApp(
        rawQuery: String,
        installedApps: List<InstalledAppInfo>,
        preferredCurrentPkg: String = "",
        extraAliases: Map<String, List<String>> = emptyMap()
    ): InstalledAppInfo? {
        val qTrim = rawQuery.trim()
        if (qTrim.isEmpty() || installedApps.isEmpty()) return null

        val preferredLower = preferredCurrentPkg.trim().lowercase(Locale.ROOT)
        val normalizedApps = installedApps.map { info ->
            val folded = info.foldedName.ifBlank { TurkishText.foldTrWords(info.displayName) }
            val compact = TurkishText.foldTrCompact(folded)
            NormalizedApp(
                info = info,
                lowerPkg = info.packageName.trim().lowercase(Locale.ROOT),
                folded = folded,
                compact = compact,
                tokens = folded.split(" ").filter { it.isNotEmpty() }
            )
        }
        val byLowerPkg = HashMap<String, NormalizedApp>(normalizedApps.size)
        for (app in normalizedApps) {
            byLowerPkg.putIfAbsent(app.lowerPkg, app)
        }

        // 0. Exact package name match.
        val qLower = qTrim.lowercase(Locale.ROOT)
        if (!qLower.contains(" ")) {
            byLowerPkg[qLower]?.let { return it.info }
        }

        val qPrimary = TurkishText.foldTrWords(qTrim)
        if (qPrimary.isEmpty()) return null
        val qFixed = TurkishText.foldTrWords(TurkishText.fixSpeechTypos(qTrim))
        val primaryVariants = LinkedHashSet<String>().apply {
            add(qPrimary)
            if (qFixed.isNotEmpty()) add(qFixed)
        }.toList()

        val suffixVariants = buildSuffixStrippedVariants(qTrim, primaryVariants)

        // Normalize caller-provided aliases so extraAliases take precedence over defaults.
        val normalizedExtraAliases = LinkedHashMap<String, List<String>>(extraAliases.size)
        for ((key, pkgs) in extraAliases) {
            val normKey = TurkishText.foldTrWords(key)
            if (normKey.isNotEmpty() && pkgs.isNotEmpty()) {
                normalizedExtraAliases[normKey] = pkgs
            }
        }

        // 1. Alias map on primary queries (prefers preferredCurrentPkg when in candidates).
        for (variant in primaryVariants) {
            resolveAliasMatch(variant, normalizedExtraAliases, byLowerPkg, preferredLower)?.let { return it }
        }

        // 2. Exact folded name on primary queries.
        for (variant in primaryVariants) {
            pickPreferred(normalizedApps.filter { it.folded == variant }, preferredLower)?.let { return it.info }
        }

        // 3. Spaceless compact exact match on primary queries ("yemek sepeti" <-> "yemeksepeti").
        for (variant in primaryVariants) {
            val compact = TurkishText.foldTrCompact(variant)
            if (compact.isNotEmpty()) {
                pickPreferred(normalizedApps.filter { it.compact == compact }, preferredLower)?.let { return it.info }
            }
        }

        // 4. Suffix-stripped exact / alias / compact match.
        for (variant in suffixVariants) {
            resolveAliasMatch(variant, normalizedExtraAliases, byLowerPkg, preferredLower)?.let { return it }
            pickPreferred(normalizedApps.filter { it.folded == variant }, preferredLower)?.let { return it.info }
            val compact = TurkishText.foldTrCompact(variant)
            if (compact.isNotEmpty()) {
                pickPreferred(normalizedApps.filter { it.compact == compact }, preferredLower)?.let { return it.info }
            }
        }

        val allVariants = primaryVariants + suffixVariants

        // 5. Whole-word / token prefix match.
        for (variant in allVariants) {
            findTokenMatch(variant, normalizedApps, preferredLower)?.let { return it.info }
        }

        // 6. Substring match (len >= 3).
        for (variant in allVariants) {
            val vCompact = TurkishText.foldTrCompact(variant)
            if (vCompact.length < 3) continue
            val candidates = normalizedApps.filter { app ->
                app.folded.contains(variant) || app.compact.contains(vCompact)
            }
            if (candidates.isNotEmpty()) {
                return candidates.minWith(
                    compareByDescending<NormalizedApp> { preferredLower.isNotEmpty() && it.lowerPkg == preferredLower }
                        .thenByDescending { it.compact.startsWith(vCompact) || it.folded.startsWith(variant) }
                        .thenBy { abs(it.compact.length - vCompact.length) }
                ).info
            }
        }

        // 7. Bounded Levenshtein fuzzy match with strict length/similarity guards.
        var bestApp: NormalizedApp? = null
        var bestIsFullMatch = false
        var bestSim = 0.0
        var bestDist = Int.MAX_VALUE
        for (variant in allVariants) {
            val vCompact = TurkishText.foldTrCompact(variant)
            if (vCompact.length < 4) continue
            val vTokens = variant.split(" ").filter { it.isNotEmpty() }

            for (app in normalizedApps) {
                // Full compact string fuzzy match.
                if (app.compact.length >= 4) {
                    val sim = boundedFuzzySimilarity(vCompact, app.compact)
                    if (sim != null) {
                        val dist = TurkishText.levenshtein(vCompact, app.compact)
                        if (isBetterFuzzy(app, true, sim, dist, bestApp, bestIsFullMatch, bestSim, bestDist, preferredLower)) {
                            bestApp = app
                            bestIsFullMatch = true
                            bestSim = sim
                            bestDist = dist
                        }
                    }
                }
                // Single-token fuzzy match (e.g. "instgram" against "Instagram Lite").
                if (vTokens.size == 1 && vTokens[0].length >= 4) {
                    val qt = vTokens[0]
                    for (at in app.tokens) {
                        if (at.length < 4) continue
                        val sim = boundedFuzzySimilarity(qt, at) ?: continue
                        val dist = TurkishText.levenshtein(qt, at)
                        if (isBetterFuzzy(app, false, sim, dist, bestApp, bestIsFullMatch, bestSim, bestDist, preferredLower)) {
                            bestApp = app
                            bestIsFullMatch = false
                            bestSim = sim
                            bestDist = dist
                        }
                    }
                }
            }
        }
        return bestApp?.info
    }

    fun formatContextHeader(
        ecosystem: DeviceEcosystem,
        appName: String,
        activePackage: String,
        category: AppCategory
    ): String {
        val cleanName = appName.trim().ifBlank { "Bilinmiyor" }
        val cleanPkg = activePackage.trim().ifBlank { "bilinmiyor" }
        return "Cihaz: ${ecosystem.displayName} | Aktif: $cleanName ($cleanPkg) | Kategori: ${category.labelTr}"
    }

    private data class NormalizedApp(
        val info: InstalledAppInfo,
        val lowerPkg: String,
        val folded: String,
        val compact: String,
        val tokens: List<String>
    )

    private fun resolveAliasMatch(
        queryKey: String,
        extraAliases: Map<String, List<String>>,
        byLowerPkg: Map<String, NormalizedApp>,
        preferredLower: String
    ): InstalledAppInfo? {
        val compactKey = TurkishText.foldTrCompact(queryKey)
        val keysToCheck = LinkedHashSet<String>().apply {
            add(queryKey)
            if (compactKey.isNotEmpty()) add(compactKey)
        }
        for (key in keysToCheck) {
            val extra = extraAliases[key]
            val defaults = DEFAULT_APP_ALIASES[key]
            if (extra == null && defaults == null) continue
            val merged = LinkedHashSet<String>()
            extra?.forEach { pkg -> pkg.trim().lowercase(Locale.ROOT).takeIf { it.isNotEmpty() }?.let(merged::add) }
            defaults?.forEach { pkg -> pkg.trim().lowercase(Locale.ROOT).takeIf { it.isNotEmpty() }?.let(merged::add) }
            if (preferredLower.isNotEmpty() && preferredLower in merged) {
                byLowerPkg[preferredLower]?.let { return it.info }
            }
            for (candidate in merged) {
                byLowerPkg[candidate]?.let { return it.info }
            }
        }
        return null
    }

    private fun buildSuffixStrippedVariants(rawTrim: String, primaryVariants: List<String>): List<String> {
        val variants = LinkedHashSet<String>()
        val primarySet = primaryVariants.toSet()

        fun addIfUseful(raw: String) {
            val folded = TurkishText.foldTrWords(raw)
            val compact = TurkishText.foldTrCompact(folded)
            if (compact.length >= 3 && folded !in primarySet) {
                variants.add(folded)
            }
        }

        // Apostrophe-separated Turkish case suffixes (e.g., "Yemeksepeti'ni", "WhatsApp'ta").
        if (APOSTROPHE_SUFFIX_REGEX.containsMatchIn(rawTrim)) {
            addIfUseful(APOSTROPHE_SUFFIX_REGEX.replace(rawTrim, ""))
        }

        // Existing repo helper for Turkish accusative stripping.
        addIfUseful(TurkishText.stripTurkishAccusative(rawTrim))
        for (primary in primaryVariants) {
            addIfUseful(TurkishText.stripTurkishAccusative(primary))
        }

        // Plain folded Turkish case suffixes (e.g., -nde, -nden, -de, -da, -den, -dan, -te, -ta, -e, -a).
        for (primary in primaryVariants) {
            for (suffix in FOLDED_TURKISH_SUFFIXES) {
                if (primary.endsWith(suffix)) {
                    val stem = primary.removeSuffix(suffix).trim()
                    if (TurkishText.foldTrCompact(stem).length >= 3) {
                        addIfUseful(stem)
                    }
                }
            }
        }
        return variants.toList()
    }

    private fun pickPreferred(candidates: List<NormalizedApp>, preferredLower: String): NormalizedApp? {
        if (candidates.isEmpty()) return null
        if (preferredLower.isNotEmpty()) {
            candidates.firstOrNull { it.lowerPkg == preferredLower }?.let { return it }
        }
        return candidates.first()
    }

    private fun findTokenMatch(
        variant: String,
        apps: List<NormalizedApp>,
        preferredLower: String
    ): NormalizedApp? {
        val qTokens = variant.split(" ").filter { it.isNotEmpty() }
        if (qTokens.isEmpty()) return null
        val qCompact = TurkishText.foldTrCompact(variant)
        if (qCompact.length < 2) return null

        var best: NormalizedApp? = null
        var bestScore = -1
        var bestLenDiff = Int.MAX_VALUE
        for (app in apps) {
            if (app.tokens.isEmpty()) continue
            val allExact = qTokens.all { qt -> app.tokens.any { at -> at == qt } }
            val allPrefix = !allExact && qTokens.all { qt ->
                app.tokens.any { at -> at == qt || (qt.length >= 3 && at.startsWith(qt)) }
            }
            if (!allExact && !allPrefix) continue
            val score = (if (allExact) 2 else 1) +
                (if (preferredLower.isNotEmpty() && app.lowerPkg == preferredLower) 4 else 0)
            val lenDiff = abs(app.compact.length - qCompact.length)
            if (score > bestScore || (score == bestScore && lenDiff < bestLenDiff)) {
                best = app
                bestScore = score
                bestLenDiff = lenDiff
            }
        }
        return best
    }

    private fun boundedFuzzySimilarity(query: String, target: String): Double? {
        if (query.length < 4 || target.length < 4) return null
        val maxLen = maxOf(query.length, target.length)
        val allowedDist = when {
            maxLen <= 4 -> 0
            maxLen <= 7 -> 1
            maxLen <= 11 -> 2
            else -> 3
        }
        if (allowedDist == 0) return null
        val dist = TurkishText.levenshtein(query, target)
        if (dist > allowedDist) return null
        val sim = TurkishText.similarity(query, target)
        return if (sim >= 0.80) sim else null
    }

    private fun isBetterFuzzy(
        cand: NormalizedApp,
        candIsFull: Boolean,
        candSim: Double,
        candDist: Int,
        best: NormalizedApp?,
        bestIsFull: Boolean,
        bestSim: Double,
        bestDist: Int,
        preferredLower: String
    ): Boolean {
        if (best == null) return true
        if (candSim != bestSim) return candSim > bestSim
        if (candIsFull != bestIsFull) return candIsFull
        val candPref = preferredLower.isNotEmpty() && cand.lowerPkg == preferredLower
        val bestPref = preferredLower.isNotEmpty() && best.lowerPkg == preferredLower
        if (candPref != bestPref) return candPref
        return candDist < bestDist
    }
}
