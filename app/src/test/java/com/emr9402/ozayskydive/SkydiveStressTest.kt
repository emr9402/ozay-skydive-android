package com.emr9402.ozayskydive

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class SkydiveStressTest {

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
                            401 -> "Unauthorized"
                            429 -> "Too Many Requests"
                            500 -> "Internal Server Error"
                            502 -> "Bad Gateway"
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
                        // ignore abrupt test disconnect
                    }
                }
            }
        }, "MockGeminiServer").apply {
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

    private fun startMockGeminiServer(
        handler: (model: String, requestBody: String, callIndex: Int) -> Pair<Int, String>
    ): Pair<MockGeminiServer, MutableList<Pair<String, String>>> {
        val server = MockGeminiServer(handler)
        return server to server.recorded
    }

    private fun wrapCandidateText(text: String): String {
        return JSONObject()
            .put(
                "candidates",
                org.json.JSONArray().put(
                    JSONObject().put(
                        "content",
                        JSONObject().put(
                            "parts",
                            org.json.JSONArray().put(JSONObject().put("text", text))
                        )
                    )
                )
            )
            .toString()
    }

    @Test
    fun realHttpChain503Then429Then500Then200FailoverAndStickyModel() {
        val (server, recorded) = startMockGeminiServer { model, _, _ ->
            when (model) {
                "gemini-3.8-flash" -> 503 to """{"error":{"code":503,"message":"Model overloaded"}}"""
                "gemini-helium" -> 429 to """{"error":{"code":429,"message":"Rate limit reached"}}"""
                "gemini-3.6-flash" -> 500 to """{"error":{"code":500,"message":"Internal fault"}}"""
                "gemini-3.5-flash-lite" -> 200 to wrapCandidateText(
                    """{"plan":["Sohbete gir","Ekran görüntüsü al"],"thought":"Hedef bulundu","expected_screen":"Sohbet","progress":"yaklasiyor","step_label":"Sohbete dokun","action":"tap_id","params":{"id":11}}"""
                )
                else -> 500 to """{"error":{"message":"Unexpected model $model"}}"""
            }
        }
        val origBase = GeminiAgentClient.apiBaseUrl
        try {
            GeminiAgentClient.apiBaseUrl = "http://127.0.0.1:${server.port}/v1beta/models"
            val session = ModelChainSession(ModelChainExecutor.MODEL_CHAIN)
            val switches = mutableListOf<Pair<String, Int?>>()
            var sleepBucket = 0L
            val sleepBuckets = mutableListOf<Long>()
            var executedScreenActions = 0

            val act1 = GeminiAgentClient.requestNextActionWithApiKey(
                apiKey = "unit-test-dummy-token",
                goal = "WhatsApp'ta X'in sohbetine gir, ekran görüntüsü al, sonra Oxay'a at",
                step = 1,
                maxSteps = 20,
                activeAppName = "WhatsApp",
                activePackage = "com.whatsapp",
                screenInfo = "1080x2400",
                uiSummary = "[11] X",
                currentPlan = emptyList(),
                completedSteps = emptyList(),
                hasSavedScreenshot = false,
                savedScreenshotPackage = "",
                screenshotBase64 = null,
                modelSession = session,
                switchDelayMs = 600L,
                sleepFn = { sleepBucket += it },
                onModelSwitch = { nextModel, code ->
                    // During HTTP failover no screen action is executed
                    assertEquals(0, executedScreenActions)
                    switches.add(nextModel to code)
                    sleepBuckets.add(sleepBucket)
                    sleepBucket = 0L
                }
            )
            // After onModelSwitch, ModelChainExecutor sleeps 600ms, so capture trailing bucket
            if (sleepBucket > 0L) sleepBuckets.add(sleepBucket)
            executedScreenActions++

            assertEquals("tap_id", act1.action)
            assertEquals(11, act1.id)
            assertEquals("Sohbet", act1.expectedScreen)
            assertEquals("yaklasiyor", act1.progress)
            assertEquals("gemini-3.5-flash-lite", session.currentModel)
            assertTrue(session.isUsingFallback)
            assertEquals(
                listOf("gemini-3.8-flash", "gemini-helium", "gemini-3.6-flash", "gemini-3.5-flash-lite"),
                recorded.map { it.first }
            )
            assertEquals(
                listOf("gemini-helium" to 503, "gemini-3.6-flash" to 429, "gemini-3.5-flash-lite" to 500),
                switches
            )
            assertEquals(listOf(0L, 600L, 600L, 600L), sleepBuckets)

            // Step 2 must stick to gemini-3.5-flash-lite without calling earlier failed models
            val countBeforeStep2 = recorded.size
            val act2 = GeminiAgentClient.requestNextActionWithApiKey(
                apiKey = "unit-test-dummy-token",
                goal = "WhatsApp'ta X'in sohbetine gir",
                step = 2,
                maxSteps = 20,
                activeAppName = "WhatsApp",
                activePackage = "com.whatsapp",
                screenInfo = "1080x2400",
                uiSummary = "[11] X",
                currentPlan = act1.plan,
                completedSteps = listOf("Adım 1: tap_id([11])"),
                hasSavedScreenshot = false,
                savedScreenshotPackage = "",
                screenshotBase64 = null,
                steeringInstructions = listOf("Oxay yerine KişiBeta'ya gönder"),
                modelSession = session,
                switchDelayMs = 600L,
                sleepFn = {}
            )
            assertEquals("tap_id", act2.action)
            assertEquals(countBeforeStep2 + 1, recorded.size)
            assertEquals("gemini-3.5-flash-lite", recorded.last().first)
            val step2Body = recorded.last().second
            assertTrue(step2Body.contains("WhatsApp'ta X'in sohbetine gir"))
            assertTrue(step2Body.contains("Ekran görüntüsü al"))
            assertTrue(step2Body.contains("Adım 1: tap_id([11])"))
            assertTrue(step2Body.contains("Oxay yerine KişiBeta'ya gönder"))
        } finally {
            GeminiAgentClient.apiBaseUrl = origBase
            server.stop()
        }
    }

    @Test
    fun realHttpAllModelsFailEmbeddedErrorMalformedHtmlAnd401FastFail() {
        val origBase = GeminiAgentClient.apiBaseUrl

        // 1) All 5 return HTTP 503 -> full code + short message
        val (s503, r503) = startMockGeminiServer { _, _, _ ->
            503 to """{"error":{"code":503,"message":"Service busy right now"}}"""
        }
        try {
            GeminiAgentClient.apiBaseUrl = "http://127.0.0.1:${s503.port}/v1beta/models"
            GeminiAgentClient.requestNextActionWithApiKey(
                apiKey = "unit-test-dummy-token",
                goal = "Test",
                step = 1,
                maxSteps = 20,
                activeAppName = "WhatsApp",
                activePackage = "com.whatsapp",
                screenInfo = "1080x2400",
                uiSummary = "",
                currentPlan = emptyList(),
                completedSteps = emptyList(),
                hasSavedScreenshot = false,
                savedScreenshotPackage = "",
                screenshotBase64 = null,
                sleepFn = {}
            )
            fail("Expected AgentFriendlyException")
        } catch (e: AgentFriendlyException) {
            assertEquals(5, r503.size)
            assertTrue(e.message!!.contains("503"))
            assertTrue(e.message!!.contains("Service busy right now"))
        } finally {
            GeminiAgentClient.apiBaseUrl = origBase
            s503.stop()
        }

        // 2) All 5 return HTTP 429 -> QuotaExceededException with 429
        val (s429, r429) = startMockGeminiServer { _, _, _ ->
            429 to """{"error":{"code":429,"message":"Daily quota exhausted"}}"""
        }
        try {
            GeminiAgentClient.apiBaseUrl = "http://127.0.0.1:${s429.port}/v1beta/models"
            GeminiAgentClient.requestNextActionWithApiKey(
                apiKey = "unit-test-dummy-token",
                goal = "Test",
                step = 1,
                maxSteps = 20,
                activeAppName = "WhatsApp",
                activePackage = "com.whatsapp",
                screenInfo = "1080x2400",
                uiSummary = "",
                currentPlan = emptyList(),
                completedSteps = emptyList(),
                hasSavedScreenshot = false,
                savedScreenshotPackage = "",
                screenshotBase64 = null,
                sleepFn = {}
            )
            fail("Expected QuotaExceededException")
        } catch (e: QuotaExceededException) {
            assertEquals(5, r429.size)
            assertTrue(e.message!!.contains("429"))
            assertTrue(e.message!!.contains("Daily quota exhausted"))
        } finally {
            GeminiAgentClient.apiBaseUrl = origBase
            s429.stop()
        }

        // 3) HTTP 401 fails fast on model #1 without cycling chain
        val (s401, r401) = startMockGeminiServer { _, _, _ ->
            401 to """{"error":{"message":"Invalid API key"}}"""
        }
        try {
            GeminiAgentClient.apiBaseUrl = "http://127.0.0.1:${s401.port}/v1beta/models"
            GeminiAgentClient.requestNextActionWithApiKey(
                apiKey = "unit-test-dummy-token",
                goal = "Test",
                step = 1,
                maxSteps = 20,
                activeAppName = "WhatsApp",
                activePackage = "com.whatsapp",
                screenInfo = "1080x2400",
                uiSummary = "",
                currentPlan = emptyList(),
                completedSteps = emptyList(),
                hasSavedScreenshot = false,
                savedScreenshotPackage = "",
                screenshotBase64 = null,
                sleepFn = {}
            )
            fail("Expected AgentFriendlyException")
        } catch (e: AgentFriendlyException) {
            assertEquals(1, r401.size)
            assertTrue(e.message!!.contains("401"))
        } finally {
            GeminiAgentClient.apiBaseUrl = origBase
            s401.stop()
        }

        // 4) HTTP 200 with embedded 503 error and HTTP 200 malformed HTML body fail over cleanly to model #3
        val (sWeird, rWeird) = startMockGeminiServer { model, _, _ ->
            when (model) {
                "gemini-3.8-flash" -> 200 to """{"error":{"code":503,"message":"Embedded overload"}}"""
                "gemini-helium" -> 200 to "<html><body>502 Bad Gateway</body></html>"
                "gemini-3.6-flash" -> 200 to wrapCandidateText("""{"action":"done","speak":"Kurtarıldı"}""")
                else -> 500 to "{}"
            }
        }
        try {
            GeminiAgentClient.apiBaseUrl = "http://127.0.0.1:${sWeird.port}/v1beta/models"
            val act = GeminiAgentClient.requestNextActionWithApiKey(
                apiKey = "unit-test-dummy-token",
                goal = "Test",
                step = 1,
                maxSteps = 20,
                activeAppName = "Chrome",
                activePackage = "com.android.chrome",
                screenInfo = "1080x2400",
                uiSummary = "",
                currentPlan = emptyList(),
                completedSteps = emptyList(),
                hasSavedScreenshot = false,
                savedScreenshotPackage = "",
                screenshotBase64 = null,
                sleepFn = {}
            )
            assertEquals("done", act.action)
            assertEquals("Kurtarıldı", act.speak)
            assertEquals(listOf("gemini-3.8-flash", "gemini-helium", "gemini-3.6-flash"), rWeird.map { it.first })
        } finally {
            GeminiAgentClient.apiBaseUrl = origBase
            sWeird.stop()
        }
    }

    @Test
    fun realHttpBrokenAndMarkdownTurkishJsonAutoRepairs() {
        val (server, recorded) = startMockGeminiServer { _, _, idx ->
            if (idx == 1) {
                200 to wrapCandidateText("""{"plan":["Adım 1"],"thought":"ğüşiöç""")
            } else {
                200 to wrapCandidateText(
                    "Açıklama {\"ornek\":1}:\n```json\n" +
                        """{"plan":["Yaz","Doğrula"],"thought":"Türkçe ğüşiöçİĞÜŞÖÇ tamam","step_label":"Metin yazılıyor","action":"tap_and_type","params":{"id":3,"text":"Merhaba ğüşiöç İĞÜŞÖÇ!","clear_first":"evet","submit":1}}""" +
                        "\n```"
                )
            }
        }
        val origBase = GeminiAgentClient.apiBaseUrl
        try {
            GeminiAgentClient.apiBaseUrl = "http://127.0.0.1:${server.port}/v1beta/models"
            val retryStatuses = mutableListOf<String>()
            val act = GeminiAgentClient.requestNextActionWithApiKey(
                apiKey = "unit-test-dummy-token",
                goal = "Mesaj kutusuna Türkçe yaz",
                step = 1,
                maxSteps = 20,
                activeAppName = "WhatsApp",
                activePackage = "com.whatsapp",
                screenInfo = "1080x2400",
                uiSummary = "[3] Mesaj",
                currentPlan = emptyList(),
                completedSteps = emptyList(),
                hasSavedScreenshot = false,
                savedScreenshotPackage = "",
                screenshotBase64 = null,
                sleepFn = {},
                onRetryStatus = { retryStatuses.add(it) }
            )
            assertEquals(2, recorded.size)
            assertTrue(recorded[1].second.contains("geçerli JSON"))
            assertTrue(retryStatuses.any { it.contains("düzeltiliyor") })
            assertEquals("tap_and_type", act.action)
            assertEquals(3, act.id)
            assertEquals("Merhaba ğüşiöç İĞÜŞÖÇ!", act.text)
            assertTrue(act.clearFirst)
            assertTrue(act.submit)
        } finally {
            GeminiAgentClient.apiBaseUrl = origBase
            server.stop()
        }
    }

    @Test
    fun malformedJsonFuzzAndLongTurkishMultiStepCommandsNeverCrashOrHijack() {
        val longCommands = listOf(
            "WhatsApp'ta X'in sohbetine gir, ekran görüntüsü al, bulamazsan arama çubuğuna yaz, sonra Oxay'a at",
            "Chrome aç, hava durumu ara, ekran görüntüsü çekip mesajlara yapıştır",
            "Ayarlara girip Wi-Fi nereden kapatılır bana göster ve işaretle",
            "Instagram aç; hikaye ekle; galeriye bak; vazgeçmeden paylaş",
            "Spotify aç veya YouTube Music aç",
            "Bu ekrandaki mesajı sil ama önce onay sor",
            "WhatsApp'a girip ğüşiöç İĞÜŞÖÇ test mesajını bul ve Oxay'a yolla",
            "Telegram aç\nekran görüntüsü al",
            "Dosyalar aç... sonra resimleri kontrol et",
            "Ayarlar nasıl açılır öğret"
        )
        for (cmd in longCommands) {
            val folded = TurkishText.foldTrWords(cmd)
            assertFalse("Local shortcut must not hijack: $cmd", LocalShortcutGuard.isShortSingleCommand(cmd, folded))
            assertFalse("Open-app shortcut must not hijack: $cmd", LocalShortcutGuard.canUseOpenAppShortcut(cmd, folded))
        }
        val mainLong = longCommands.first()
        assertEquals(mainLong, TurkishText.resolveSelfCorrection(mainLong))

        // Valid complex/weird JSON cases parse without crashing
        val tricky = AgentActionParser.parseStrict(
            "Ön not {\"debug\":true}\n```json\n" +
                """{"action":"tap_xy","params":{"x":"512.7","y":300.2,"confirm_required":1,"text":null},"thought":"ğüşiöç İĞÜŞÖÇ"}""" +
                "\n```"
        )
        assertEquals("tap_xy", tricky.action)
        assertEquals(513, tricky.x)
        assertEquals(300, tricky.y)
        assertTrue(tricky.confirmRequired)
        assertEquals("", tricky.text)

        val confirmEv = AgentActionParser.parseStrict(
            """{"action":"tap_id","params":{"id":4,"confirm_required":"evet","confirm_text":"Gönderilsin mi?"}}"""
        )
        assertTrue(confirmEv.confirmRequired)
        assertEquals("Gönderilsin mi?", confirmEv.confirmText)

        // Very long 5000-char Turkish payload
        val hugeText = "ğüşiöçİĞÜŞÖÇ ".repeat(400)
        val hugeAction = AgentActionParser.parseStrict(
            JSONObject()
                .put("action", "type_text")
                .put("params", JSONObject().put("text", hugeText))
                .toString()
        )
        assertEquals("type_text", hugeAction.action)
        assertTrue(hugeAction.text.startsWith("ğüşiöçİĞÜŞÖÇ"))

        // Malformed inputs must throw JSONException cleanly (never NPE/IndexOutOfBounds)
        val invalidPayloads = listOf(
            "",
            "   ",
            "merhaba dünya",
            "{",
            "}}{{",
            """{"action":"tap_id","params":{"id":1""",
            """{"thought":"missing action key"}""",
            """{"action":""}""",
            """{"action":null}""",
            """```json\n{"thought":"unclosed string```""",
            "[]",
            "null",
            """{"not_action": 123} {"still_not_action": "abc"}"""
        )
        for (bad in invalidPayloads) {
            try {
                AgentActionParser.parseStrict(bad)
                fail("Expected JSONException for: $bad")
            } catch (_: JSONException) {
                // expected
            }
        }
    }

    @Test
    fun crisisLoopCaptureAndExitReenterStress() {
        // 1) Same screen 3x unchanged -> tiered recovery escalates 1 -> 2 -> handoff
        val loopGuard = LoopGuard()
        val planner = RecoveryPlanner()
        val sig = "com.whatsapp|hash1|img1"
        assertEquals(0, loopGuard.observeScreen(sig))
        planner.observeNewScreen(sig, screenChanged = true, previousProgress = "")
        assertTrue(planner.evaluateBeforeExecution(sig, "tap_id", "tap_id:9", 0, hasInAppSearch = true).allowExecution)
        loopGuard.recordAction("tap_id:9")
        planner.recordExecuted(sig, "tap_id", "tap_id:9", "Buton 9", "Sohbet ekranı")

        // Unchanged #1 -> Layer 1 blocks repeated tap_id and hints tap_xy
        assertEquals(1, loopGuard.observeScreen(sig))
        planner.observeNewScreen(sig, screenChanged = false, previousProgress = "ayni")
        val d1 = planner.evaluateBeforeExecution(sig, "tap_id", "tap_id:9", 1, hasInAppSearch = true)
        assertFalse(d1.allowExecution)
        assertTrue(d1.warningForPrompt!!.contains("tap_xy"))

        // Unchanged #2 -> Layer 2 hints in-app search tap_and_type
        assertEquals(2, loopGuard.observeScreen(sig))
        planner.observeNewScreen(sig, screenChanged = false, previousProgress = "ayni")
        val l2Hint = planner.buildPromptRecoveryContext(unchangedCount = 2, hasInAppSearch = true, interruptHint = null)
        assertTrue(l2Hint!!.contains("tap_and_type"))
        val d2 = planner.evaluateBeforeExecution(sig, "tap_id", "tap_id:9", 2, hasInAppSearch = true)
        assertFalse(d2.allowExecution)
        assertTrue(d2.escalateToHandoff)
        assertTrue(d2.warningForPrompt!!.contains("ask_user"))

        // Unchanged #3 -> LoopGuard stuck warning & repeat block
        assertEquals(3, loopGuard.observeScreen(sig))
        assertNotNull(loopGuard.buildStuckWarning("tap_id(9)"))

        // 2) Consecutive capture_shot / save_screenshot on unchanged screen blocked, allowed on screen change
        val capGuard = LoopGuard()
        capGuard.observeScreen("S_CAP_1")
        assertFalse(capGuard.shouldBlockConsecutiveCapture("capture_shot"))
        capGuard.recordExecutedAction("capture_shot")
        assertTrue(capGuard.shouldBlockConsecutiveCapture("capture_shot"))
        assertTrue(capGuard.shouldBlockConsecutiveCapture("save_screenshot"))
        capGuard.observeScreen("S_CAP_2")
        assertFalse(capGuard.shouldBlockConsecutiveCapture("capture_shot"))

        // 3) back -> launcher -> open_app exit-reenter loop broken
        val launcher = "com.google.android.apps.nexuslauncher"
        val nav = AppNavigationGuard()
        nav.observeScreen("com.whatsapp", "u1", launcher)
        assertTrue(nav.evaluateBack("WhatsApp'ta Oxay bul", "com.whatsapp", "WhatsApp", hasInAppSearch = false, defaultLauncherPkg = launcher).allowed)
        nav.recordActionExecuted("back", "com.whatsapp")
        nav.observeScreen(launcher, "home", launcher)
        // Re-opening once allowed with warning
        val reopen = nav.evaluateOpenApp("WhatsApp'ta Oxay bul", "whatsapp", "com.whatsapp", launcher, "Ana Ekran", launcher)
        assertTrue(reopen.allowed)
        assertNotNull(reopen.warningForPrompt)
        nav.recordActionExecuted("open_app", launcher, "com.whatsapp", "whatsapp")
        // Second back immediately inside WhatsApp is blocked -> directs to tap_and_type search
        nav.observeScreen("com.whatsapp", "u1", launcher)
        val blockedBack = nav.evaluateBack("WhatsApp'ta Oxay bul", "com.whatsapp", "WhatsApp", hasInAppSearch = true, defaultLauncherPkg = launcher)
        assertFalse(blockedBack.allowed)
        assertTrue(blockedBack.warningForPrompt!!.contains("tap_and_type"))

        // 4) Steering resets loop/nav/recovery cleanly without discarding user intent
        loopGuard.resetOnUserSteering()
        nav.resetOnUserSteering()
        planner.resetOnUserSteeringOrHandoff()
        assertEquals(0, loopGuard.unchangedCount)
        assertEquals(0, planner.noProgressStreak)
        assertTrue(nav.evaluateOpenApp("WhatsApp aç", "whatsapp", "com.whatsapp", launcher, "Ana Ekran", launcher).allowed)
    }

    @Test
    fun securityContactsSteeringAnnotationsAndConfigInvariants() {
        // 1) Ambiguous contacts must NEVER auto-resolve to ExactSingle
        val contacts = listOf(
            ContactMatcher.RawContact("Ahmet Yılmaz", "+905551112233"),
            ContactMatcher.RawContact("Ahmet Kaya", "+905554445566"),
            ContactMatcher.RawContact("Can Öz", "0532 100 20 30"),
            ContactMatcher.RawContact("Can Öz", "0532 100 20 99")
        )
        assertTrue(ContactMatcher.matchContacts("Ahmet", contacts) is ContactMatcher.ContactMatchResult.Ambiguous)
        assertTrue(ContactMatcher.matchContacts("Can Öz", contacts) is ContactMatcher.ContactMatchResult.Ambiguous)
        assertTrue(ContactMatcher.matchContacts("Zzz", contacts) is ContactMatcher.ContactMatchResult.NotFound)
        assertEquals(VoiceConfirmDecision.CANCEL, VoiceConfirmParser.parseConfirmDecision("evet ama iptal"))
        assertEquals(VoiceConfirmDecision.CANCEL, VoiceConfirmParser.parseConfirmDecision("gönderme"))

        // 2) SensitiveActionGuard covers conjugated messaging sends, explicit calls, delete, payment, confirmRequired
        assertNotNull(SensitiveActionGuard.getSensitiveReason("Mesajı gönder", "", "com.whatsapp", false))
        assertNotNull(SensitiveActionGuard.getSensitiveReason("Videoyu gönder", "", "com.whatsapp", false))
        assertNotNull(SensitiveActionGuard.getSensitiveReason("", "com.whatsapp:id/send_media_button", "com.whatsapp", false))
        assertNotNull(SensitiveActionGuard.getSensitiveReason("Sesli arama", "", "com.whatsapp", false))
        assertNotNull(SensitiveActionGuard.getSensitiveReason("Ara", "call_button", "com.google.android.dialer", false))
        assertNotNull(SensitiveActionGuard.getSensitiveReason("Kalıcı sil", "", "com.android.files", false))
        assertNotNull(SensitiveActionGuard.getSensitiveReason("Satın al", "", "com.shop.app", false))
        assertNotNull(SensitiveActionGuard.getSensitiveReason("Normal buton", "", "com.example.app", true))
        // Safe buttons must NOT false-trigger
        assertNull(SensitiveActionGuard.getSensitiveReason("Gönderilenler", "", "com.whatsapp", false))
        assertNull(SensitiveActionGuard.getSensitiveReason("Ara", "search_bar", "com.whatsapp", false))
        assertNull(SensitiveActionGuard.getSensitiveReason("Profil", "", "com.instagram.android", false))

        // 3) Annotation overlay actions parse cleanly
        val ann = AgentActionParser.parseStrict(
            """{"action":"annotate_screen","params":{"shape":"circle","x":250,"y":600,"label":"Buraya dokun","color":"turuncu","text_color":"beyaz","bg_color":"siyah"}}"""
        )
        assertEquals("annotate_screen", ann.action)
        assertEquals("#FB923C", ann.annotations[0].strokeColorHex)
        assertEquals("clear_annotations", AgentActionParser.parseStrict("""{"action":"clear_annotations"}""").action)

        // 4) Static project invariants: FileProvider, optional camera/telephony features, hint, TTS default off, no forbidden wake word
        val root = generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/AndroidManifest.xml").exists() }
            ?: fail("Repository root not found") as Nothing

        val manifest = File(root, "app/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("androidx.core.content.FileProvider"))
        assertTrue(manifest.contains("\${applicationId}.fileprovider"))
        assertTrue(manifest.contains("""android:name="android.hardware.camera" android:required="false""""))
        assertTrue(manifest.contains("""android:name="android.hardware.telephony" android:required="false""""))

        val filePaths = File(root, "app/src/main/res/xml/file_paths.xml").readText()
        assertTrue(filePaths.contains("""path="skydive_shots/""""))

        val layoutXml = File(root, "app/src/main/res/layout/activity_main.xml").readText()
        assertTrue(layoutXml.contains("""android:hint="Komut yaz...""""))

        val clientSrc = File(root, "app/src/main/java/com/emr9402/ozayskydive/GeminiAgentClient.kt").readText()
        assertTrue(clientSrc.contains("""sp.getBoolean("tts_enabled", false)"""))
        assertTrue(clientSrc.contains(""".putBoolean("tts_enabled", false)"""))

        val wakePhrase = ("hey" + " " + "sky")
        val sourceDirs = listOf(File(root, "app/src/main"), File(root, "pc-skydive"))
        for (dir in sourceDirs) {
            dir.walkTopDown()
                .filter { it.isFile && (it.extension in setOf("kt", "java", "xml", "py", "md", "bat")) }
                .forEach { file ->
                    val content = file.readText().lowercase()
                    assertFalse("Forbidden wake phrase found in ${file.path}", content.contains(wakePhrase))
                }
        }
    }
}
