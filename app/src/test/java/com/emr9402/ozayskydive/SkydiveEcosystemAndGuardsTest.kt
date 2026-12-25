package com.emr9402.ozayskydive

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class SkydiveEcosystemAndGuardsTest {

    private class MockGeminiServer(
        private val handler: (model: String, requestBody: String, callIndex: Int) -> Pair<Int, String>
    ) {
        private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val running = AtomicBoolean(true)
        private val counter = AtomicInteger(0)
        val recorded: MutableList<Pair<String, String>> = CopyOnWriteArrayList()
        val port: Int get() = socket.localPort

        private val thread = Thread({
            while (running.get()) {
                val client = try {
                    socket.accept()
                } catch (_: SocketException) {
                    break
                } catch (_: Exception) {
                    if (!running.get()) break else continue
                }
                client.use { conn ->
                    try {
                        conn.soTimeout = 5000
                        val input = BufferedInputStream(conn.getInputStream())
                        val headerBuf = ByteArrayOutputStream()
                        var prev3 = -1
                        var prev2 = -1
                        var prev1 = -1
                        while (true) {
                            val b = input.read()
                            if (b == -1) return@use
                            headerBuf.write(b)
                            if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) {
                                break
                            }
                            prev3 = prev2
                            prev2 = prev1
                            prev1 = b
                        }
                        val headerText = headerBuf.toString(StandardCharsets.UTF_8.name())
                        val lines = headerText.split("\r\n")
                        val reqLine = lines.firstOrNull().orEmpty()
                        val rawTarget = reqLine.split(" ").getOrNull(1).orEmpty()
                        val path = rawTarget.substringBefore("?")
                        val contentLength = lines
                            .drop(1)
                            .firstOrNull { it.lowercase().startsWith("content-length:") }
                            ?.substringAfter(":")
                            ?.trim()
                            ?.toIntOrNull()
                            ?: 0
                        val bodyBytes = ByteArray(contentLength)
                        var offset = 0
                        while (offset < contentLength) {
                            val read = input.read(bodyBytes, offset, contentLength - offset)
                            if (read <= 0) break
                            offset += read
                        }
                        val body = String(bodyBytes, 0, offset, StandardCharsets.UTF_8)
                        val model = path.substringAfterLast("/").substringBefore(":generateContent")
                        recorded.add(model to body)
                        val idx = counter.incrementAndGet()
                        val (status, respBody) = handler(model, body, idx)
                        val respBytes = respBody.toByteArray(StandardCharsets.UTF_8)
                        val reason = when (status) {
                            200 -> "OK"
                            400 -> "Bad Request"
                            401 -> "Unauthorized"
                            404 -> "Not Found"
                            429 -> "Too Many Requests"
                            500 -> "Internal Server Error"
                            502 -> "Bad Gateway"
                            503 -> "Service Unavailable"
                            504 -> "Gateway Timeout"
                            else -> "Status"
                        }
                        val contentType = if (respBody.trimStart().startsWith("<")) {
                            "text/html; charset=utf-8"
                        } else {
                            "application/json; charset=utf-8"
                        }
                        val out = conn.getOutputStream()
                        val respHeader = (
                            "HTTP/1.1 $status $reason\r\n" +
                                "Content-Type: $contentType\r\n" +
                                "Content-Length: ${respBytes.size}\r\n" +
                                "Connection: close\r\n\r\n"
                            ).toByteArray(StandardCharsets.UTF_8)
                        out.write(respHeader)
                        out.write(respBytes)
                        out.flush()
                    } catch (_: Exception) {
                        // ignore abrupt test disconnect
                    }
                }
            }
        }, "EcosystemMockGeminiServer").apply {
            isDaemon = true
            start()
        }

        fun stop() {
            running.set(false)
            try {
                socket.close()
            } catch (_: Exception) {
            }
            thread.join(1000)
        }
    }

    private fun wrapCandidateText(text: String): String {
        return JSONObject()
            .put(
                "candidates",
                JSONArray().put(
                    JSONObject().put(
                        "content",
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", text))
                        )
                    )
                )
            )
            .toString()
    }

    private fun callClient(
        baseUrl: String,
        goal: String = "Test komutu",
        activeAppName: String = "Yemeksepeti",
        activePackage: String = "com.inovel.app.yemeksepeti",
        deviceEcosystem: DeviceEcosystem = DeviceEcosystem.SAMSUNG_ONE_UI,
        activeAppCategory: AppCategory = AppCategory.COMMERCE_FOOD,
        modelSession: ModelChainSession = ModelChainSession(ModelChainExecutor.MODEL_CHAIN)
    ): AgentAction {
        val origBase = GeminiAgentClient.apiBaseUrl
        return try {
            GeminiAgentClient.apiBaseUrl = baseUrl
            GeminiAgentClient.requestNextActionWithApiKey(
                apiKey = "unit-test-dummy-token",
                goal = goal,
                step = 1,
                maxSteps = 20,
                activeAppName = activeAppName,
                activePackage = activePackage,
                screenInfo = "1080x2400 (koordinatlar 0..1000 normalize)",
                uiSummary = "[1] Ara",
                currentPlan = emptyList(),
                completedSteps = emptyList(),
                hasSavedScreenshot = false,
                savedScreenshotPackage = "",
                screenshotBase64 = null,
                modelSession = modelSession,
                sleepFn = {},
                deviceEcosystem = deviceEcosystem,
                activeAppCategory = activeAppCategory
            )
        } finally {
            GeminiAgentClient.apiBaseUrl = origBase
        }
    }

    private fun sampleInstalledApps(): List<InstalledAppInfo> = listOf(
        InstalledAppInfo("com.inovel.app.yemeksepeti", "Yemeksepeti", "yemeksepeti", AppCategory.COMMERCE_FOOD),
        InstalledAppInfo("com.getir", "Getir", "getir", AppCategory.COMMERCE_FOOD),
        InstalledAppInfo("trendyol.com", "Trendyol", "trendyol", AppCategory.COMMERCE_FOOD),
        InstalledAppInfo("com.pozitron.hepsiburada", "Hepsiburada", "hepsiburada", AppCategory.COMMERCE_FOOD),
        InstalledAppInfo("com.inomera.sm", "Migros", "migros", AppCategory.COMMERCE_FOOD),
        InstalledAppInfo("com.amazon.mshop.android.shopping", "Amazon Shopping", "amazon shopping", AppCategory.COMMERCE_FOOD),
        InstalledAppInfo("com.instagram.android", "Instagram", "instagram", AppCategory.SOCIAL_MEDIA),
        InstalledAppInfo("com.instagram.lite", "Instagram Lite", "instagram lite", AppCategory.SOCIAL_MEDIA),
        InstalledAppInfo("com.whatsapp", "WhatsApp", "whatsapp", AppCategory.MESSAGING),
        InstalledAppInfo("com.whatsapp.w4b", "WhatsApp Business", "whatsapp business", AppCategory.MESSAGING),
        InstalledAppInfo("org.telegram.messenger", "Telegram", "telegram", AppCategory.MESSAGING),
        InstalledAppInfo("com.spotify.music", "Spotify", "spotify", AppCategory.MEDIA_ENTERTAINMENT),
        InstalledAppInfo("tr.gov.turkiye.edevlet.kapisi", "e-Devlet", "e devlet", AppCategory.FINANCE_BANKING)
    )

    @Test
    fun deviceEcosystemAndLauncherDetectionCoverAllSixEcosystems() {
        assertEquals(
            DeviceEcosystem.SAMSUNG_ONE_UI,
            AppEcosystemKnowledge.detectDeviceEcosystem("samsung", "samsung", "SM-S928B", "One UI 6.1")
        )
        assertEquals(
            DeviceEcosystem.HUAWEI_EMUI_HARMONY,
            AppEcosystemKnowledge.detectDeviceEcosystem("HUAWEI", "HUAWEI", "ELS-NX9", "EMUI 12")
        )
        assertEquals(
            DeviceEcosystem.HUAWEI_EMUI_HARMONY,
            AppEcosystemKnowledge.detectDeviceEcosystem("HONOR", "HONOR", "BVL-AN16", "MagicOS 8")
        )
        assertEquals(
            DeviceEcosystem.HUAWEI_EMUI_HARMONY,
            AppEcosystemKnowledge.detectDeviceEcosystem("unknown", "unknown", "", "HarmonyOS 4.0")
        )
        assertEquals(
            DeviceEcosystem.XIAOMI_MIUI_HYPEROS,
            AppEcosystemKnowledge.detectDeviceEcosystem("Xiaomi", "Redmi", "2311DRK48G", "HyperOS 1.0")
        )
        assertEquals(
            DeviceEcosystem.XIAOMI_MIUI_HYPEROS,
            AppEcosystemKnowledge.detectDeviceEcosystem("Xiaomi", "POCO", "M2102J20SG", "MIUI 14")
        )
        assertEquals(
            DeviceEcosystem.OPPO_REALME_COLOROS,
            AppEcosystemKnowledge.detectDeviceEcosystem("OPPO", "OPPO", "CPH2581", "ColorOS 14")
        )
        assertEquals(
            DeviceEcosystem.OPPO_REALME_COLOROS,
            AppEcosystemKnowledge.detectDeviceEcosystem("realme", "realme", "RMX3820", "Realme UI 5.0")
        )
        assertEquals(
            DeviceEcosystem.OPPO_REALME_COLOROS,
            AppEcosystemKnowledge.detectDeviceEcosystem("OnePlus", "OnePlus", "CPH2573", "OxygenOS 14")
        )
        assertEquals(
            DeviceEcosystem.VIVO_FUNTOUCH,
            AppEcosystemKnowledge.detectDeviceEcosystem("vivo", "vivo", "V2307", "Funtouch OS 14")
        )
        assertEquals(
            DeviceEcosystem.VIVO_FUNTOUCH,
            AppEcosystemKnowledge.detectDeviceEcosystem("vivo", "iQOO", "I2220", "OriginOS 4")
        )
        assertEquals(
            DeviceEcosystem.PIXEL_STOCK,
            AppEcosystemKnowledge.detectDeviceEcosystem("Google", "google", "Pixel 9 Pro", "AP2A.240905.003")
        )
        assertEquals(
            DeviceEcosystem.PIXEL_STOCK,
            AppEcosystemKnowledge.detectDeviceEcosystem("Motorola", "motorola", "Edge 50", "Stock Android")
        )

        val expectedLaunchersByEcosystem = mapOf(
            DeviceEcosystem.SAMSUNG_ONE_UI to listOf("com.sec.android.app.launcher", "com.samsung.android.app.launcher"),
            DeviceEcosystem.HUAWEI_EMUI_HARMONY to listOf("com.huawei.android.launcher", "com.hihonor.android.launcher"),
            DeviceEcosystem.XIAOMI_MIUI_HYPEROS to listOf("com.miui.home", "com.mi.android.globallauncher", "com.xiaomi.launcher"),
            DeviceEcosystem.OPPO_REALME_COLOROS to listOf(
                "com.oppo.launcher",
                "com.coloros.launcher",
                "com.oplus.launcher",
                "com.realme.launcher",
                "net.oneplus.launcher",
                "com.oneplus.launcher"
            ),
            DeviceEcosystem.VIVO_FUNTOUCH to listOf("com.bbk.launcher2", "com.vivo.launcher"),
            DeviceEcosystem.PIXEL_STOCK to listOf(
                "com.google.android.apps.nexuslauncher",
                "com.android.launcher3",
                "com.android.launcher"
            )
        )
        for ((eco, launchers) in expectedLaunchersByEcosystem) {
            for (pkg in launchers) {
                assertTrue("Expected $pkg in ${eco.name}", pkg in eco.launcherPackages)
                assertTrue("Expected $pkg in ALL_ECOSYSTEM_LAUNCHER_PACKAGES", pkg in AppEcosystemKnowledge.ALL_ECOSYSTEM_LAUNCHER_PACKAGES)
                assertTrue("Expected isLauncherPackage($pkg) == true", AppNavigationGuard.isLauncherPackage(pkg))
                assertEquals(AppCategory.SYSTEM_SETTINGS, AppEcosystemKnowledge.classifyApp(pkg))
            }
        }
        assertFalse(AppNavigationGuard.isLauncherPackage("com.inovel.app.yemeksepeti"))
        assertFalse(AppNavigationGuard.isLauncherPackage("com.whatsapp"))
    }

    @Test
    fun classifyAppHandlesTurkishAndGlobalAppsAndRawAndroidCategories() {
        // Commerce & food
        assertEquals(AppCategory.COMMERCE_FOOD, AppEcosystemKnowledge.classifyApp("com.inovel.app.yemeksepeti", "Yemeksepeti"))
        assertEquals(AppCategory.COMMERCE_FOOD, AppEcosystemKnowledge.classifyApp("com.getir", "Getir"))
        assertEquals(AppCategory.COMMERCE_FOOD, AppEcosystemKnowledge.classifyApp("trendyol.com", "Trendyol"))
        assertEquals(AppCategory.COMMERCE_FOOD, AppEcosystemKnowledge.classifyApp("com.trendyol", "Trendyol"))
        assertEquals(AppCategory.COMMERCE_FOOD, AppEcosystemKnowledge.classifyApp("com.pozitron.hepsiburada", "Hepsiburada"))
        assertEquals(AppCategory.COMMERCE_FOOD, AppEcosystemKnowledge.classifyApp("com.inomera.sm", "Migros"))
        assertEquals(AppCategory.COMMERCE_FOOD, AppEcosystemKnowledge.classifyApp("com.migros.app", "Migros"))
        assertEquals(AppCategory.COMMERCE_FOOD, AppEcosystemKnowledge.classifyApp("com.amazon.mshop.android.shopping", "Amazon"))

        // Social media
        assertEquals(AppCategory.SOCIAL_MEDIA, AppEcosystemKnowledge.classifyApp("com.instagram.android", "Instagram"))
        assertEquals(AppCategory.SOCIAL_MEDIA, AppEcosystemKnowledge.classifyApp("com.zhiliaoapp.musically", "TikTok"))
        assertEquals(AppCategory.SOCIAL_MEDIA, AppEcosystemKnowledge.classifyApp("com.twitter.android", "X"))

        // Messaging
        assertEquals(AppCategory.MESSAGING, AppEcosystemKnowledge.classifyApp("com.whatsapp", "WhatsApp"))
        assertEquals(AppCategory.MESSAGING, AppEcosystemKnowledge.classifyApp("org.telegram.messenger", "Telegram"))

        // Banking & e-Devlet
        assertEquals(AppCategory.FINANCE_BANKING, AppEcosystemKnowledge.classifyApp("com.ziraat.ziraatmobil", "Ziraat Mobil"))
        assertEquals(AppCategory.FINANCE_BANKING, AppEcosystemKnowledge.classifyApp("com.garanti.cepsubesi", "Garanti BBVA"))
        assertEquals(AppCategory.FINANCE_BANKING, AppEcosystemKnowledge.classifyApp("com.pozitiftech.iscep", "İşCep"))
        assertEquals(AppCategory.FINANCE_BANKING, AppEcosystemKnowledge.classifyApp("com.akbank.android.apps.akbank_direkt", "Akbank"))
        assertEquals(AppCategory.FINANCE_BANKING, AppEcosystemKnowledge.classifyApp("com.mobillium.papara", "Papara"))
        assertEquals(AppCategory.FINANCE_BANKING, AppEcosystemKnowledge.classifyApp("tr.gov.turkiye.edevlet.kapisi", "e-Devlet"))

        // Education
        assertEquals(AppCategory.EDUCATION, AppEcosystemKnowledge.classifyApp("tr.gov.meb.eokul", "e-Okul"))
        assertEquals(AppCategory.EDUCATION, AppEcosystemKnowledge.classifyApp("tr.gov.eba.hesap", "EBA"))

        // Navigation & maps
        assertEquals(AppCategory.NAVIGATION_TRAVEL, AppEcosystemKnowledge.classifyApp("com.google.android.apps.maps", "Maps"))
        assertEquals(AppCategory.NAVIGATION_TRAVEL, AppEcosystemKnowledge.classifyApp("com.huawei.maps.app", "Petal Maps"))
        assertEquals(AppCategory.NAVIGATION_TRAVEL, AppEcosystemKnowledge.classifyApp("ru.yandex.yandexmaps", "Yandex Maps"))

        // Music & video (including Amazon Prime Video override over commerce substring)
        assertEquals(AppCategory.MEDIA_ENTERTAINMENT, AppEcosystemKnowledge.classifyApp("com.spotify.music", "Spotify"))
        assertEquals(AppCategory.MEDIA_ENTERTAINMENT, AppEcosystemKnowledge.classifyApp("com.netflix.mediaclient", "Netflix"))
        assertEquals(AppCategory.MEDIA_ENTERTAINMENT, AppEcosystemKnowledge.classifyApp("com.amazon.avod.thirdpartyclient", "Amazon Prime Video"))
        assertEquals(AppCategory.MEDIA_ENTERTAINMENT, AppEcosystemKnowledge.classifyApp("com.example.stream", "Amazon Prime Video"))

        // Games & Settings & edge heuristics
        assertEquals(AppCategory.GAMES, AppEcosystemKnowledge.classifyApp("com.supercell.clashroyale", "Clash Royale"))
        assertEquals(AppCategory.SYSTEM_SETTINGS, AppEcosystemKnowledge.classifyApp("com.android.settings", "Ayarlar"))
        assertEquals(AppCategory.SYSTEM_SETTINGS, AppEcosystemKnowledge.classifyApp("com.huawei.appmarket", "AppGallery"))
        assertEquals(AppCategory.PRODUCTIVITY_TOOLS, AppEcosystemKnowledge.classifyApp("com.openai.chatgpt", "ChatGPT"))
        assertEquals(AppCategory.GENERAL, AppEcosystemKnowledge.classifyApp("com.fcbarcelona.app", "FC Barcelona"))

        // Pure-JVM raw ApplicationInfo.category ints 0..8
        val unknownPkg = "com.example.opaqueapp"
        assertEquals(AppCategory.GAMES, AppEcosystemKnowledge.classifyApp(unknownPkg, "Opaque", 0))
        assertEquals(AppCategory.MEDIA_ENTERTAINMENT, AppEcosystemKnowledge.classifyApp(unknownPkg, "Opaque", 1))
        assertEquals(AppCategory.MEDIA_ENTERTAINMENT, AppEcosystemKnowledge.classifyApp(unknownPkg, "Opaque", 2))
        assertEquals(AppCategory.PRODUCTIVITY_TOOLS, AppEcosystemKnowledge.classifyApp(unknownPkg, "Opaque", 3))
        assertEquals(AppCategory.SOCIAL_MEDIA, AppEcosystemKnowledge.classifyApp(unknownPkg, "Opaque", 4))
        assertEquals(AppCategory.GENERAL, AppEcosystemKnowledge.classifyApp(unknownPkg, "Opaque", 5))
        assertEquals(AppCategory.NAVIGATION_TRAVEL, AppEcosystemKnowledge.classifyApp(unknownPkg, "Opaque", 6))
        assertEquals(AppCategory.PRODUCTIVITY_TOOLS, AppEcosystemKnowledge.classifyApp(unknownPkg, "Opaque", 7))
        assertEquals(AppCategory.SYSTEM_SETTINGS, AppEcosystemKnowledge.classifyApp(unknownPkg, "Opaque", 8))
        assertEquals(AppCategory.GENERAL, AppEcosystemKnowledge.classifyApp(unknownPkg, "Opaque", -1))
    }

    @Test
    fun findBestMatchingAppHandlesTyposSpacelessTurkishSuffixesAndPreferredPkg() {
        val apps = sampleInstalledApps()

        // Typos
        assertEquals("com.inovel.app.yemeksepeti", AppEcosystemKnowledge.findBestMatchingApp("yemeksepedi", apps)?.packageName)
        assertEquals("com.instagram.android", AppEcosystemKnowledge.findBestMatchingApp("instgram", apps)?.packageName)
        assertEquals("com.whatsapp", AppEcosystemKnowledge.findBestMatchingApp("whatsap", apps)?.packageName)

        // Spaceless / spaced equivalence
        assertEquals("com.inovel.app.yemeksepeti", AppEcosystemKnowledge.findBestMatchingApp("yemek sepeti", apps)?.packageName)
        val spacedApps = listOf(InstalledAppInfo("com.inovel.app.yemeksepeti", "Yemek Sepeti", "yemek sepeti", AppCategory.COMMERCE_FOOD))
        assertEquals("com.inovel.app.yemeksepeti", AppEcosystemKnowledge.findBestMatchingApp("yemeksepeti", spacedApps)?.packageName)

        // Turkish suffixes (plain & apostrophe)
        assertEquals("trendyol.com", AppEcosystemKnowledge.findBestMatchingApp("trendyola", apps)?.packageName)
        assertEquals("com.getir", AppEcosystemKnowledge.findBestMatchingApp("getirden", apps)?.packageName)
        assertEquals("com.pozitron.hepsiburada", AppEcosystemKnowledge.findBestMatchingApp("hepsiburadada", apps)?.packageName)
        assertEquals("com.whatsapp", AppEcosystemKnowledge.findBestMatchingApp("WhatsApp'ta", apps)?.packageName)
        assertEquals("com.inovel.app.yemeksepeti", AppEcosystemKnowledge.findBestMatchingApp("Yemeksepeti'ni", apps)?.packageName)
        assertEquals("tr.gov.turkiye.edevlet.kapisi", AppEcosystemKnowledge.findBestMatchingApp("e-devlet'te", apps)?.packageName)

        // Prefer currently active foreground package among valid candidates
        assertEquals(
            "com.whatsapp.w4b",
            AppEcosystemKnowledge.findBestMatchingApp("whatsapp", apps, preferredCurrentPkg = "com.whatsapp.w4b")?.packageName
        )
        assertEquals(
            "com.instagram.lite",
            AppEcosystemKnowledge.findBestMatchingApp("instagram", apps, preferredCurrentPkg = "com.instagram.lite")?.packageName
        )

        // Short unrelated noise must not falsely fuzzy-match
        assertNull(AppEcosystemKnowledge.findBestMatchingApp("zzzz", apps))
        assertNull(AppEcosystemKnowledge.findBestMatchingApp("   ", apps))
    }

    @Test
    fun formatContextHeaderMatchesExactContract() {
        assertEquals(
            "Cihaz: Samsung One UI | Aktif: Yemeksepeti (com.inovel.app.yemeksepeti) | Kategori: Sipariş/E-ticaret",
            AppEcosystemKnowledge.formatContextHeader(
                DeviceEcosystem.SAMSUNG_ONE_UI,
                "Yemeksepeti",
                "com.inovel.app.yemeksepeti",
                AppCategory.COMMERCE_FOOD
            )
        )
        assertEquals(
            "Cihaz: Pixel/Stock Android | Aktif: Bilinmiyor (bilinmiyor) | Kategori: Genel Uygulama",
            AppEcosystemKnowledge.formatContextHeader(
                DeviceEcosystem.PIXEL_STOCK,
                " ",
                "",
                AppCategory.GENERAL
            )
        )
    }

    @Test
    fun localScreenshotGuardMatchesStandaloneOnlyAndRejectsMultiStep() {
        val positiveInputs = listOf(
            "ekran görüntüsü çek",
            "ekran görüntüsü al",
            "ekran goruntusu cek",
            "ekran goruntusu al",
            "ss al",
            "ss çek",
            "screenshot çek",
            "  Ekran   Görüntüsü   Çek  "
        )
        for (raw in positiveInputs) {
            val folded = TurkishText.foldTrWords(raw)
            assertTrue("Expected true for '$raw' (folded='$folded')", LocalShortcutGuard.isLocalScreenshotCommand(folded))
        }

        val negativeInputs = listOf(
            "ekran görüntüsü çekip Oxay'a at",
            "WhatsApp'a gir ekran görüntüsü çek",
            "ekran görüntüsü al ve paylaş",
            "ekran görüntüsü alıp kaydet",
            "bunu ekran görüntüsü çek",
            "whatsapp aç"
        )
        for (raw in negativeInputs) {
            val folded = TurkishText.foldTrWords(raw)
            assertFalse("Expected false for '$raw' (folded='$folded')", LocalShortcutGuard.isLocalScreenshotCommand(folded))
        }
    }

    @Test
    fun modelChainFailoverOnlyOccursOnStrictRetryableErrorsAndNeverFabricatesServerErrors() {
        // Retryable code set check
        assertEquals(setOf(429, 500, 502, 503, 504), ModelChainExecutor.RETRYABLE_HTTP_CODES)
        for (code in listOf(429, 500, 502, 503, 504)) {
            assertTrue(ModelChainExecutor.isRetryableHttpCode(code))
        }
        for (code in listOf(200, 302, 400, 401, 403, 404, 408, 422)) {
            assertFalse(ModelChainExecutor.isRetryableHttpCode(code))
        }

        // Unit-level ModelChainExecutor: retryable HTTP codes + SocketTimeoutException + IOException fail over
        for (code in listOf(503, 429, 500, 502, 504)) {
            val called = mutableListOf<String>()
            val act = ModelChainExecutor.execute(
                session = ModelChainSession(ModelChainExecutor.MODEL_CHAIN),
                sleepFn = {},
                callModel = { model, _ ->
                    called.add(model)
                    if (called.size == 1) throw HttpRetryableException(code, "Temporary $code")
                    """{"action":"done","params":{"speak":"OK"}}"""
                }
            )
            assertEquals("done", act.action)
            assertEquals(ModelChainExecutor.MODEL_CHAIN.take(2), called)
        }

        for (networkErr in listOf(SocketTimeoutException("timeout"), IOException("reset"))) {
            val called = mutableListOf<String>()
            val act = ModelChainExecutor.execute(
                session = ModelChainSession(ModelChainExecutor.MODEL_CHAIN),
                sleepFn = {},
                callModel = { model, _ ->
                    called.add(model)
                    if (called.size == 1) throw networkErr
                    """{"action":"done","params":{"speak":"OK"}}"""
                }
            )
            assertEquals("done", act.action)
            assertEquals(ModelChainExecutor.MODEL_CHAIN.take(2), called)
        }

        // Non-retryable HTTP codes (404, 400, 401) must NOT switch models
        for (code in listOf(404, 400, 401)) {
            val called = mutableListOf<String>()
            try {
                ModelChainExecutor.execute(
                    session = ModelChainSession(ModelChainExecutor.MODEL_CHAIN),
                    sleepFn = {},
                    callModel = { model, _ ->
                        called.add(model)
                        throw HttpRetryableException(code, "Non-retryable $code")
                    }
                )
                fail("Expected AgentFriendlyException for HTTP $code")
            } catch (e: AgentFriendlyException) {
                assertEquals(1, called.size)
                assertTrue(e.message!!.contains(code.toString()))
            }
        }

        // Local RuntimeException / IllegalStateException propagate directly without switching models
        val runtimeErr = RuntimeException("Local bug")
        val runtimeCalled = mutableListOf<String>()
        try {
            ModelChainExecutor.execute(
                session = ModelChainSession(ModelChainExecutor.MODEL_CHAIN),
                sleepFn = {},
                callModel = { model, _ ->
                    runtimeCalled.add(model)
                    throw runtimeErr
                }
            )
            fail("Expected RuntimeException")
        } catch (e: RuntimeException) {
            assertSame(runtimeErr, e)
            assertEquals(1, runtimeCalled.size)
        }

        val stateErr = IllegalStateException("Local state error")
        val stateCalled = mutableListOf<String>()
        try {
            ModelChainExecutor.execute(
                session = ModelChainSession(ModelChainExecutor.MODEL_CHAIN),
                sleepFn = {},
                callModel = { model, _ ->
                    stateCalled.add(model)
                    throw stateErr
                }
            )
            fail("Expected IllegalStateException")
        } catch (e: IllegalStateException) {
            assertSame(stateErr, e)
            assertEquals(1, stateCalled.size)
        }

        // Real loopback HTTP tests via GeminiAgentClient
        // 1) 404, 400, 401 fail immediately on model #1 without switching
        for (code in listOf(404, 400, 401)) {
            val server = MockGeminiServer { _, _, _ ->
                code to """{"error":{"code":$code,"message":"Client error $code"}}"""
            }
            try {
                callClient("http://127.0.0.1:${server.port}/v1beta/models")
                fail("Expected AgentFriendlyException for HTTP $code")
            } catch (e: AgentFriendlyException) {
                assertEquals("HTTP $code must not switch models", 1, server.recorded.size)
                assertTrue(e.message!!.contains(code.toString()))
            } finally {
                server.stop()
            }
        }

        // 2) Non-HTML malformed JSON bodies ("not json", "{broken") do NOT switch models or fabricate HTTP 502
        for (badBody in listOf("not json", "{broken")) {
            val server = MockGeminiServer { _, _, _ -> 200 to badBody }
            try {
                callClient("http://127.0.0.1:${server.port}/v1beta/models")
                fail("Expected JSONException for body '$badBody'")
            } catch (_: JSONException) {
                assertEquals("Malformed non-HTML body must not switch models", 1, server.recorded.size)
            } finally {
                server.stop()
            }
        }

        // 3) HTML 502 Bad Gateway DOES still fail over cleanly to model #2
        val html502Server = MockGeminiServer { model, _, _ ->
            if (model == "gemini-3.5-flash-lite") {
                200 to "<html><head><title>502 Bad Gateway</title></head><body>502 Bad Gateway</body></html>"
            } else {
                200 to wrapCandidateText("""{"action":"done","params":{"speak":"Kurtarıldı"}}""")
            }
        }
        try {
            val act = callClient("http://127.0.0.1:${html502Server.port}/v1beta/models")
            assertEquals("done", act.action)
            assertEquals(listOf("gemini-3.5-flash-lite", "gemini-3.8-flash"), html502Server.recorded.map { it.first })
        } finally {
            html502Server.stop()
        }

        // 4) Real HTTP 500 -> 502 -> 504 -> 429 -> 200 chain succeeds on model #5
        val statusSeq = listOf(500, 502, 504, 429)
        val chainServer = MockGeminiServer { _, _, idx ->
            if (idx <= statusSeq.size) {
                val c = statusSeq[idx - 1]
                c to """{"error":{"code":$c,"message":"Retryable $c"}}"""
            } else {
                200 to wrapCandidateText("""{"action":"done","params":{"speak":"Zincir OK"}}""")
            }
        }
        try {
            val act = callClient("http://127.0.0.1:${chainServer.port}/v1beta/models")
            assertEquals("done", act.action)
            assertEquals(ModelChainExecutor.MODEL_CHAIN, chainServer.recorded.map { it.first })
        } finally {
            chainServer.stop()
        }
    }

    @Test
    fun appNavigationGuardBlocksSameAppOpenAndHardLocksBackAfterLauncherDrop() {
        val ecoLaunchers = listOf(
            "com.sec.android.app.launcher",         // Samsung One UI
            "com.huawei.android.launcher",          // Huawei EMUI/HarmonyOS
            "com.miui.home",                        // Xiaomi MIUI/HyperOS
            "com.coloros.launcher",                 // Oppo/Realme ColorOS
            "com.vivo.launcher",                    // Vivo FuntouchOS/OriginOS
            "com.google.android.apps.nexuslauncher" // Pixel/Stock Android
        )

        // Same-app open_app must emit the exact required phrase
        val sameAppGuard = AppNavigationGuard()
        sameAppGuard.observeScreen("com.inovel.app.yemeksepeti", "home_ui", ecoLaunchers.first())
        val sameRes = sameAppGuard.evaluateOpenApp(
            goal = "Yemeksepeti'nde pizza ara",
            requestedApp = "yemeksepeti",
            resolvedTargetPkg = "com.inovel.app.yemeksepeti",
            activePkg = "com.inovel.app.yemeksepeti",
            activeAppName = "Yemeksepeti",
            defaultLauncherPkg = ecoLaunchers.first()
        )
        assertFalse(sameRes.allowed)
        assertTrue(sameRes.warningForPrompt!!.contains("Zaten bu uygulamanın içindesin, mevcut ekranda devam et"))

        // Hard launcher-drop lock survives deeper navigation on re-entry across all 6 ecosystems
        val appPkg = "com.inovel.app.yemeksepeti"
        for (launcher in ecoLaunchers) {
            val guard = AppNavigationGuard()
            guard.observeScreen(appPkg, "root_ui", launcher)
            guard.recordLauncherDropFromBack(appPkg)
            // Ignore bogus/launcher inputs
            guard.recordLauncherDropFromBack("")
            guard.recordLauncherDropFromBack("bilinmiyor")
            guard.recordLauncherDropFromBack(launcher)

            // Re-enter app and navigate deeper across multiple screens/actions
            guard.observeScreen(launcher, "launcher_ui", launcher)
            assertTrue(guard.evaluateOpenApp("Yemeksepeti'nde pizza ara", "yemeksepeti", appPkg, launcher, "Ana Ekran", launcher).allowed)
            guard.recordActionExecuted("open_app", launcher, appPkg, "yemeksepeti")

            guard.observeScreen(appPkg, "root_ui", launcher)
            guard.recordActionExecuted("tap_id", appPkg)
            guard.observeScreen(appPkg, "restaurant_list", launcher)
            guard.recordActionExecuted("tap_and_type", appPkg)
            guard.observeScreen(appPkg, "search_results", launcher)
            guard.recordActionExecuted("scroll_and_find", appPkg)
            guard.observeScreen(appPkg, "menu_detail", launcher)

            // Still hard-locked despite navigating deeper after re-entry
            val lockedBack = guard.evaluateBack("Yemeksepeti'nde pizza ara", appPkg, "Yemeksepeti", hasInAppSearch = true, defaultLauncherPkg = launcher)
            assertFalse("Expected back locked on launcher=$launcher even after deeper navigation", lockedBack.allowed)

            // Explicit user back goal unlocks back
            val explicitBack = guard.evaluateBack("geri git", appPkg, "Yemeksepeti", hasInAppSearch = true, defaultLauncherPkg = launcher)
            assertTrue(explicitBack.allowed)

            // User steering clears lock completely
            guard.resetOnUserSteering()
            val afterSteering = guard.evaluateBack("Yemeksepeti'nde pizza ara", appPkg, "Yemeksepeti", hasInAppSearch = true, defaultLauncherPkg = launcher)
            assertTrue("Expected back unlocked after resetOnUserSteering for launcher=$launcher", afterSteering.allowed)
        }
    }

    @Test
    fun sensitiveActionGuardRequiresConfirmationForCheckoutAndOrderPhrases() {
        val checkoutPhrases = listOf(
            "Siparişi onayla",
            "Ödemeyi tamamla",
            "Sepeti onayla",
            "Ödemeye geç",
            "Satın almayı onayla",
            "Sipariş oluştur",
            "Siparişi tamamla"
        )
        for (phrase in checkoutPhrases) {
            val reason = SensitiveActionGuard.getSensitiveReason(phrase, "", "com.inovel.app.yemeksepeti", false)
            assertNotNull("Expected confirmation required for '$phrase'", reason)
        }
        assertNull(SensitiveActionGuard.getSensitiveReason("Restoranları listele", "", "com.inovel.app.yemeksepeti", false))
    }

    @Test
    fun loopGuardBlocksExactRepeatedTapAfterOneUnchangedObservation() {
        for (tapSig in listOf("tap_id:12", "tap_xy:500,800")) {
            val guard = LoopGuard()
            assertEquals(0, guard.observeScreen("com.inovel.app.yemeksepeti|hash1"))
            guard.recordAction(tapSig)

            assertEquals(1, guard.observeScreen("com.inovel.app.yemeksepeti|hash1"))
            assertTrue("Expected $tapSig blocked after 1 unchanged observation", guard.shouldBlockRepeatedAction(tapSig))
            assertFalse(guard.shouldBlockRepeatedAction("tap_id:99"))
            assertFalse(guard.shouldBlockRepeatedAction("swipe:up"))

            // Screen change resets block immediately
            assertEquals(0, guard.observeScreen("com.inovel.app.yemeksepeti|hash2"))
            assertFalse(guard.shouldBlockRepeatedAction(tapSig))
        }
    }

    @Test
    fun geminiAgentClientLoopbackPayloadIncludesEcosystemHeaderHintsAndRule20() {
        val server = MockGeminiServer { _, _, _ ->
            200 to wrapCandidateText("""{"action":"tap_id","params":{"id":1},"expected_screen":"Arama","progress":"yaklasiyor"}""")
        }
        try {
            val act = callClient(
                baseUrl = "http://127.0.0.1:${server.port}/v1beta/models",
                goal = "Yemeksepeti'nden pizza bul",
                activeAppName = "Yemeksepeti",
                activePackage = "com.inovel.app.yemeksepeti",
                deviceEcosystem = DeviceEcosystem.SAMSUNG_ONE_UI,
                activeAppCategory = AppCategory.COMMERCE_FOOD
            )
            assertEquals("tap_id", act.action)
            assertEquals(1, server.recorded.size)
            assertEquals("gemini-3.5-flash-lite", server.recorded[0].first)

            val reqJson = JSONObject(server.recorded[0].second)
            val systemText = reqJson.getJSONObject("system_instruction")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
            val userText = reqJson.getJSONArray("contents")
                .getJSONObject(0)
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")

            assertTrue(
                userText.contains("Cihaz: Samsung One UI | Aktif: Yemeksepeti (com.inovel.app.yemeksepeti) | Kategori: Sipariş/E-ticaret")
            )
            assertTrue(userText.contains("Kategori Rehberi: ${AppCategory.COMMERCE_FOOD.navigationHint}"))
            assertTrue(userText.contains("Ekosistem Notu: ${DeviceEcosystem.SAMSUNG_ONE_UI.navigationTip}"))

            assertTrue(systemText.contains("20) Evrensel Play Store / AppGallery Kategori Navigasyonu"))
            assertTrue(systemText.contains("Yemeksepeti, Getir, Trendyol"))
            assertTrue(systemText.contains("Sosyal medya"))
            assertTrue(systemText.contains("Mesajlaşma"))
            assertTrue(systemText.contains("Diğer tüm Play Store uygulamaları"))
            assertTrue(systemText.contains("confirm_required=true"))
        } finally {
            server.stop()
        }
    }
}
