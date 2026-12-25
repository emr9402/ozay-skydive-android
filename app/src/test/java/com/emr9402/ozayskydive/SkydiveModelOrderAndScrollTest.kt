package com.emr9402.ozayskydive

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class SkydiveModelOrderAndScrollTest {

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
                            429 -> "Too Many Requests"
                            500 -> "Internal Server Error"
                            503 -> "Service Unavailable"
                            else -> "Status"
                        }
                        val out = conn.getOutputStream()
                        val respHeader = (
                            "HTTP/1.1 $status $reason\r\n" +
                                "Content-Type: application/json; charset=utf-8\r\n" +
                                "Content-Length: ${respBytes.size}\r\n" +
                                "Connection: close\r\n\r\n"
                            ).toByteArray(StandardCharsets.UTF_8)
                        out.write(respHeader)
                        out.write(respBytes)
                        out.flush()
                    } catch (_: Exception) {
                    }
                }
            }
        }, "ModelOrderAndScrollMockServer").apply {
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

    private fun wrapCandidateText(text: String): String = JSONObject()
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

    private fun somNode(
        id: Int,
        label: String,
        resId: String = "",
        normX: Int = 500,
        normY: Int = 500,
        centerX: Int = 540,
        centerY: Int = 1200,
        bottom: Int = centerY + 40,
        clickable: Boolean = true,
        editable: Boolean = false,
        scrollable: Boolean = false,
        checkable: Boolean = false
    ): SomNode = SomNode(
        id = id,
        left = (centerX - 80).coerceAtLeast(0),
        top = (centerY - 40).coerceAtLeast(0),
        right = centerX + 80,
        bottom = bottom,
        centerX = centerX,
        centerY = centerY,
        normX = normX,
        normY = normY,
        label = label,
        resId = resId,
        clickable = clickable,
        editable = editable,
        scrollable = scrollable,
        checkable = checkable,
        checked = false
    )

    @Test
    fun modelChainOrderDefaultModelAndSanitizeMatchV2Spec() {
        val expectedOrder = listOf(
            "gemini-3.8-flash",
            "gemini-helium",
            "gemini-3.6-flash",
            "gemini-3.5-flash-lite",
            "gemini-3.1-flash-lite"
        )
        assertEquals(expectedOrder, ModelChainExecutor.MODEL_CHAIN)
        assertEquals(expectedOrder, GeminiAgentClient.MODEL_CHAIN)
        assertEquals("gemini-3.8-flash", GeminiAgentClient.DEFAULT_MODEL)
        assertEquals("gemini-3.8-flash", GeminiAgentClient.sanitizeModel(""))
        assertEquals("gemini-3.8-flash", GeminiAgentClient.sanitizeModel(null))
        assertEquals("gemini-3.8-flash", GeminiAgentClient.sanitizeModel("gemini-2.0-flash"))
        assertEquals(30L * 60L * 1000L, ModelChainExecutor.REMEMBERED_MODEL_TTL_MS)
        assertEquals(ModelChainExecutor.REMEMBERED_MODEL_TTL_MS, GeminiAgentClient.WORKING_MODEL_TTL_MS)
    }

    @Test
    fun resolveRememberedModelEnforcesTtlClockRollbackAndLegacyFilter() {
        val ttl = 30L * 60L * 1000L
        val savedAt = 1_700_000_000_000L

        // Fresh (< 30 min) returns cleaned model
        assertEquals(
            "gemini-3.6-flash",
            ModelChainExecutor.resolveRememberedModel("gemini-3.6-flash", savedAt, savedAt + 10_000L, ttl)
        )
        assertEquals(
            "gemini-helium",
            ModelChainExecutor.resolveRememberedModel("models/gemini-helium", savedAt, savedAt + ttl - 1L, ttl)
        )

        // Exact TTL and expired (>= 30 min) return null
        assertNull(ModelChainExecutor.resolveRememberedModel("gemini-3.6-flash", savedAt, savedAt + ttl, ttl))
        assertNull(ModelChainExecutor.resolveRememberedModel("gemini-3.6-flash", savedAt, savedAt + ttl + 60_000L, ttl))

        // Clock rollback (nowMs < savedAtMs) returns null
        assertNull(ModelChainExecutor.resolveRememberedModel("gemini-3.6-flash", savedAt, savedAt - 1L, ttl))
        assertNull(ModelChainExecutor.resolveRememberedModel("gemini-3.6-flash", 0L, savedAt, ttl))

        // Legacy or blank models return null even when fresh
        assertNull(ModelChainExecutor.resolveRememberedModel("gemini-2.0-flash", savedAt, savedAt + 1_000L, ttl))
        assertNull(ModelChainExecutor.resolveRememberedModel("models/gemini-2.5-pro", savedAt, savedAt + 1_000L, ttl))
        assertNull(ModelChainExecutor.resolveRememberedModel("   ", savedAt, savedAt + 1_000L, ttl))
        assertNull(ModelChainExecutor.resolveRememberedModel(null, savedAt, savedAt + 1_000L, ttl))
    }

    @Test
    fun buildChainPrioritizesRememberedThenPreferredThenDefaultDeduplicated() {
        val chain = ModelChainExecutor.buildChain(
            preferredModel = "gemini-3.6-flash",
            rememberedModel = "gemini-helium"
        )
        assertEquals(
            listOf(
                "gemini-helium",
                "gemini-3.6-flash",
                "gemini-3.8-flash",
                "gemini-3.5-flash-lite",
                "gemini-3.1-flash-lite"
            ),
            chain
        )

        // Session starting on remembered model must NOT report fallback banner
        val session = ModelChainSession(chain)
        assertEquals("gemini-helium", session.currentModel)
        assertFalse(session.isUsingFallback)

        // Duplicate remembered == preferred stays deduplicated at index 0
        val dedup = ModelChainExecutor.buildChain(
            preferredModel = "models/gemini-3.5-flash-lite",
            rememberedModel = "gemini-3.5-flash-lite"
        )
        assertEquals(
            listOf(
                "gemini-3.5-flash-lite",
                "gemini-3.8-flash",
                "gemini-helium",
                "gemini-3.6-flash",
                "gemini-3.1-flash-lite"
            ),
            dedup
        )

        // Legacy remembered & preferred fall back cleanly to default MODEL_CHAIN
        assertEquals(
            ModelChainExecutor.MODEL_CHAIN,
            ModelChainExecutor.buildChain(
                preferredModel = "gemini-1.5-flash",
                rememberedModel = "gemini-2.0-flash"
            )
        )
    }

    @Test
    fun sessionTargetPackageLockIgnoresLauncherAndEmpty() {
        val guard = AppNavigationGuard()
        val samsungLauncher = "com.sec.android.app.launcher"

        guard.lockSessionTargetPackage("", samsungLauncher)
        assertNull(guard.sessionTargetPackage)

        guard.lockSessionTargetPackage("bilinmiyor", samsungLauncher)
        assertNull(guard.sessionTargetPackage)

        guard.lockSessionTargetPackage(samsungLauncher, samsungLauncher)
        assertNull(guard.sessionTargetPackage)

        guard.lockSessionTargetPackage("com.miui.home", null)
        assertNull(guard.sessionTargetPackage)

        guard.lockSessionTargetPackage("com.whatsapp", samsungLauncher)
        assertEquals("com.whatsapp", guard.sessionTargetPackage)

        // Steering reset alone does not erase locked session target package
        guard.resetOnUserSteering()
        assertEquals("com.whatsapp", guard.sessionTargetPackage)

        guard.clearSessionTargetPackage()
        assertNull(guard.sessionTargetPackage)
    }

    @Test
    fun evaluateHomeAndLauncherReturnAllowExplicitExitAndBlockTogglesOrNormalGoals() {
        val guard = AppNavigationGuard()
        val allowedGoals = listOf(
            "ana ekrana dön",
            "Ana ekrana dön lütfen",
            "uygulamadan çık",
            "uygulamayı kapat",
            "kapat",
            "çık",
            "home",
            "ana ekran"
        )
        for (g in allowedGoals) {
            assertTrue("Expected launcher return allowed for '$g'", AppNavigationGuard.isLauncherReturnAllowedByGoal(g))
            assertTrue("Expected evaluateHome allowed for '$g'", guard.evaluateHome(g, "com.whatsapp").allowed)
        }

        val blockedGoals = listOf(
            "WhatsApp'ta sohbet bul",
            "wifi kapat",
            "feneri kapat",
            "popup kapat",
            "reklamı kapat",
            "bildirimleri kapat",
            "ana ekran görüntüsü al",
            "aşağı kaydır"
        )
        for (g in blockedGoals) {
            assertFalse("Expected launcher return blocked for '$g'", AppNavigationGuard.isLauncherReturnAllowedByGoal(g))
            val dec = guard.evaluateHome(g, "com.whatsapp")
            assertFalse("Expected evaluateHome blocked for '$g'", dec.allowed)
            assertNotNull(dec.warningForPrompt)
            assertTrue(dec.warningForPrompt!!.contains("home"))
        }
    }

    @Test
    fun goalMentionsOtherAppDetectsSwitchesAndAvoidsTurkishFalsePositives() {
        val candidates = listOf("WhatsApp", "Instagram", "Not", "Ara", "Git", "Getir", "X")

        // Staying inside WhatsApp
        assertFalse(
            AppNavigationGuard.goalMentionsOtherApp(
                goal = "WhatsApp'ta sohbet bul ve ara",
                currentPkg = "com.whatsapp",
                currentAppName = "WhatsApp",
                candidateAppNames = candidates
            )
        )
        assertFalse(
            AppNavigationGuard.goalMentionsOtherApp(
                goal = "aşağı git, bir not yaz ve ana ekranda kal",
                currentPkg = "com.whatsapp",
                currentAppName = "WhatsApp",
                candidateAppNames = candidates
            )
        )
        // Verb "getir" must not trigger Getir app switch
        assertFalse(
            AppNavigationGuard.goalMentionsOtherApp(
                goal = "eski mesajları ekrana getir",
                currentPkg = "com.whatsapp",
                currentAppName = "WhatsApp",
                candidateAppNames = candidates
            )
        )
        // Ambiguous letter "x" without app context must not trigger X switch
        assertFalse(
            AppNavigationGuard.goalMentionsOtherApp(
                goal = "x kişisini bul",
                currentPkg = "com.whatsapp",
                currentAppName = "WhatsApp",
                candidateAppNames = candidates
            )
        )

        // Naming another app explicitly
        assertTrue(
            AppNavigationGuard.goalMentionsOtherApp(
                goal = "Instagram'a geç ve keşfete bak",
                currentPkg = "com.whatsapp",
                currentAppName = "WhatsApp",
                candidateAppNames = candidates
            )
        )
        assertTrue(
            AppNavigationGuard.goalMentionsOtherApp(
                goal = "YouTube aç",
                currentPkg = "com.whatsapp",
                currentAppName = "WhatsApp",
                candidateAppNames = candidates
            )
        )
        assertTrue(
            AppNavigationGuard.goalMentionsOtherApp(
                goal = "X uygulamasını aç",
                currentPkg = "com.whatsapp",
                currentAppName = "WhatsApp",
                candidateAppNames = candidates
            )
        )
        assertTrue(
            AppNavigationGuard.goalMentionsOtherApp(
                goal = "Getir'e geç",
                currentPkg = "com.whatsapp",
                currentAppName = "WhatsApp",
                candidateAppNames = candidates
            )
        )
        assertFalse(
            AppNavigationGuard.goalMentionsOtherApp(
                goal = "telefon numarasını bul",
                currentPkg = "com.whatsapp",
                currentAppName = "WhatsApp",
                candidateAppNames = candidates
            )
        )
        assertTrue(
            AppNavigationGuard.goalMentionsOtherApp(
                goal = "Ayarlar uygulamasını aç",
                currentPkg = "com.whatsapp",
                currentAppName = "WhatsApp",
                candidateAppNames = candidates
            )
        )
        assertTrue(
            AppNavigationGuard.goalMentionsOtherApp(
                goal = "Mesajlar'a geç",
                currentPkg = "com.whatsapp",
                currentAppName = "WhatsApp",
                candidateAppNames = candidates
            )
        )
    }

    @Test
    fun isLikelyAppHomeScreenAndEvaluateBackProtectAppRootScreens() {
        val screenH = 2400

        // WhatsApp/Instagram-like bottom tab root screen (no compose box, >= 2 bottom tabs)
        val waHomeNodes = listOf(
            somNode(1, "Ara", resId = "search_bar", normX = 500, normY = 130, centerX = 540, centerY = 312),
            somNode(2, "Sohbetler", resId = "tab_chats", normX = 140, normY = 950, centerX = 150, centerY = 2280),
            somNode(3, "Güncellemeler", resId = "tab_updates", normX = 380, normY = 950, centerX = 410, centerY = 2280),
            somNode(4, "Topluluklar", resId = "tab_communities", normX = 630, normY = 950, centerX = 680, centerY = 2280),
            somNode(5, "Aramalar", resId = "tab_calls", normX = 870, normY = 950, centerX = 940, centerY = 2280)
        )
        assertTrue(AppNavigationGuard.isLikelyAppHomeScreen("com.whatsapp", waHomeNodes, emptyList(), screenH))

        // Chat detail screen with compose box must NOT be classified as app home
        val chatDetailNodes = listOf(
            somNode(1, "Geri", resId = "whatsapp_toolbar_back", normX = 60, normY = 60, centerX = 65, centerY = 144),
            somNode(2, "Mesaj", resId = "entry", normX = 450, normY = 940, centerX = 480, centerY = 2256, editable = true),
            somNode(3, "Sohbetler", resId = "tab_chats", normX = 140, normY = 950, centerX = 150, centerY = 2280),
            somNode(4, "Aramalar", resId = "tab_calls", normX = 870, normY = 950, centerX = 940, centerY = 2280)
        )
        assertFalse(AppNavigationGuard.isLikelyAppHomeScreen("com.whatsapp", chatDetailNodes, emptyList(), screenH))

        // Nested screen with top-left back arrow and no bottom tabs must NOT be classified as app home
        val nestedNodes = listOf(
            somNode(1, "Yukarı git", resId = "back_button", normX = 70, normY = 70, centerX = 75, centerY = 168),
            somNode(2, "Ayar satırı", resId = "conversations_row", normX = 500, normY = 400, centerX = 540, centerY = 960)
        )
        assertFalse(AppNavigationGuard.isLikelyAppHomeScreen("com.whatsapp", nestedNodes, emptyList(), screenH))

        // Launchers must NOT be classified as app home
        assertFalse(AppNavigationGuard.isLikelyAppHomeScreen("com.sec.android.app.launcher", waHomeNodes, emptyList(), screenH))
        assertFalse(AppNavigationGuard.isLikelyAppHomeScreen("com.miui.home", waHomeNodes, emptyList(), screenH))

        // evaluateBack with isAppHomeScreen = true must emit exact Turkish guidance
        val guard = AppNavigationGuard()
        val dec = guard.evaluateBack(
            goal = "WhatsApp'ta sohbeti bul",
            activePkg = "com.whatsapp",
            activeAppName = "WhatsApp",
            hasInAppSearch = true,
            defaultLauncherPkg = "com.sec.android.app.launcher",
            isAppHomeScreen = true
        )
        assertFalse(dec.allowed)
        assertEquals(
            "Zaten uygulamanın ana ekranındasın, back basma; aşağı kaydır veya arama çubuğunu kullan",
            dec.warningForPrompt
        )
    }

    @Test
    fun shouldRecoverSessionAppFromLauncherAcrossOemLaunchers() {
        val guard = AppNavigationGuard()
        val launchers = listOf(
            "com.sec.android.app.launcher",
            "com.miui.home",
            "com.huawei.android.launcher",
            "com.google.android.apps.nexuslauncher"
        )
        guard.lockSessionTargetPackage("com.whatsapp", launchers.first())

        for (launcher in launchers) {
            assertEquals(
                "com.whatsapp",
                guard.shouldRecoverSessionAppFromLauncher(launcher, "WhatsApp'ta sohbet bul", launcher)
            )
            // Explicit exit goal disables recovery
            assertNull(
                guard.shouldRecoverSessionAppFromLauncher(launcher, "ana ekrana dön", launcher)
            )
            assertNull(
                guard.shouldRecoverSessionAppFromLauncher(launcher, "uygulamadan çık", launcher)
            )
            // Staying inside target app needs no recovery
            assertNull(
                guard.shouldRecoverSessionAppFromLauncher("com.whatsapp", "WhatsApp'ta sohbet bul", launcher)
            )
        }
    }

    @Test
    fun loopbackHttpPayloadContainsScrollableHomeLockFlagsAndRule21AndNewFailoverOrder() {
        val server = MockGeminiServer { model, _, _ ->
            if (model == "gemini-3.8-flash") {
                503 to """{"error":{"code":503,"message":"Busy"}}"""
            } else {
                200 to wrapCandidateText(
                    """{"action":"scroll_and_find","params":{"text":"KisiBeta","direction":"down"},"expected_screen":"Sohbet Listesi","progress":"yaklasiyor"}"""
                )
            }
        }
        val origBase = GeminiAgentClient.apiBaseUrl
        try {
            GeminiAgentClient.apiBaseUrl = "http://127.0.0.1:${server.port}/v1beta/models"
            val act = GeminiAgentClient.requestNextActionWithApiKey(
                apiKey = "unit-test-dummy-token",
                goal = "WhatsApp'ta KisiBeta sohbetini bul",
                step = 1,
                maxSteps = 20,
                activeAppName = "WhatsApp",
                activePackage = "com.whatsapp",
                screenInfo = "1080x2400 (koordinatlar 0..1000 normalize)",
                uiSummary = "[1] Ara\n[2] Sohbetler",
                currentPlan = emptyList(),
                completedSteps = emptyList(),
                hasSavedScreenshot = false,
                savedScreenshotPackage = "",
                screenshotBase64 = null,
                switchDelayMs = 0L,
                sleepFn = {},
                isScrollableScreen = true,
                isAppHomeScreen = true,
                sessionTargetPackage = "com.whatsapp"
            )

            assertEquals("scroll_and_find", act.action)
            assertEquals("KisiBeta", act.text)
            assertEquals(listOf("gemini-3.8-flash", "gemini-helium"), server.recorded.map { it.first })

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

            assertTrue(userText.contains("Bu ekran kaydırılabilir (scrollable: true)"))
            assertTrue(userText.contains("Ekran Rolü: Uygulama Ana Ekranı"))
            assertTrue(userText.contains("Kilitli Hedef Uygulama: com.whatsapp"))

            assertTrue(systemText.contains("21) Akıllı Kaydırarak Bulma (Scroll-to-Find)"))
            assertTrue(systemText.contains("%78 -> %25"))
            assertTrue(systemText.contains("6 kaydırma"))
            assertTrue(systemText.contains("scroll_and_find"))
        } finally {
            GeminiAgentClient.apiBaseUrl = origBase
            server.stop()
        }
    }
}
