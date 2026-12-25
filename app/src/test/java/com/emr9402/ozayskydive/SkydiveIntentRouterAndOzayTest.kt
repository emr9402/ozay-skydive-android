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
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class SkydiveIntentRouterAndOzayTest {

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
        }, "mock-gemini-router-test").apply {
            isDaemon = true
            start()
        }

        fun stop() {
            running.set(false)
            try {
                socket.close()
            } catch (_: Exception) {
            }
            try {
                thread.join(1000L)
            } catch (_: Exception) {
            }
        }
    }

    private fun wrapCandidateText(text: String): String =
        JSONObject()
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

    private fun readSourceFile(relPath: String): String {
        val candidates = listOf(
            File(relPath),
            File("..", relPath),
            File("app", relPath)
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: throw AssertionError("Source file not found for $relPath (cwd=${File(".").absolutePath})")
        return file.readText(StandardCharsets.UTF_8)
    }

    @Test
    fun parseSnapshotHandlesNativeAndStringifiedJsonMasksSecretAndBuildsRawContacts() {
        val fakeSecret = "SYNTHETIC_CFG_SECRET_TOKEN_987654"
        val nativeJson = JSONObject()
            .put(
                "playlists",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("name", "Sabah Enerjisi")
                            .put("url", "https://music.youtube.com/playlist?list=PL123")
                    )
                    .put(
                        JSONObject()
                            .put("name", "Spor")
                            .put("url", "https://open.spotify.com/playlist/sp456")
                            .put("platform", "spotify")
                    )
            )
            .put("musicPlat", "spotify")
            .put(
                "contacts",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("name", "Deniz Kaya")
                            .put("phone", "0532 111 22 33")
                            .put("role", "annem")
                    )
                    .put(
                        JSONObject()
                            .put("name", "Kardeş")
                            .put("phone", "0533 444 55 66")
                            .put("role", "kardes")
                    )
            )
            .put("notes", JSONArray().put("Süt al").put("Dişçi randevusu 15:00"))
            .put("todos", JSONArray().put(JSONObject().put("title", "Proje raporu").put("done", false).put("due", "Yarın")))
            .put("homeworks", JSONArray().put(JSONObject().put("subject", "Matematik").put("title", "Sayfa 42").put("due", "Cuma")))
            .put("sched", JSONObject().put("Pazartesi", JSONArray().put("09:00 Fizik").put("10:00 Tarih")))
            .put("cfg", JSONObject().put("key", fakeSecret).put("model", "gemini-3.6-flash"))
            .toString()

        val nativeSnap = OzayContextParser.parseSnapshot(nativeJson, nowMs = 1234L)
        assertEquals(2, nativeSnap.playlists.size)
        assertEquals("ytmusic", nativeSnap.playlists[0].platform)
        assertEquals("spotify", nativeSnap.playlists[1].platform)
        assertEquals("spotify", nativeSnap.musicPlat)
        assertEquals(2, nativeSnap.contacts.size)
        assertEquals(2, nativeSnap.notes.size)
        assertEquals(listOf("Proje raporu (Yarın)"), nativeSnap.todos)
        assertEquals(listOf("Matematik: Sayfa 42 (Cuma)"), nativeSnap.homeworks)
        assertTrue(nativeSnap.sched.contains("Pazartesi: 09:00 Fizik, 10:00 Tarih"))
        assertEquals("gemini-3.6-flash", nativeSnap.cfgModel)
        assertEquals(1234L, nativeSnap.updatedAtMs)
        assertFalse(nativeSnap.isEmpty())

        // Secret key MUST never appear in snapshot toString or prompt formatting
        assertFalse(nativeSnap.toString().contains(fakeSecret))
        val promptText = OzayContextParser.formatContextForPrompt(nativeSnap)
        assertFalse(promptText.contains(fakeSecret))
        assertFalse(promptText.contains("111 22 33"))
        assertTrue(promptText.contains("2233"))

        // toRawContacts emits name + distinct folded role (does not duplicate identical folded role)
        val rawContacts = nativeSnap.toRawContacts()
        assertEquals(3, rawContacts.size)
        assertEquals("Deniz Kaya", rawContacts[0].displayName)
        assertEquals("annem", rawContacts[1].displayName)
        assertEquals("Kardeş", rawContacts[2].displayName)

        // Stringified localStorage values for all 8 keys
        val stringifiedJson = JSONObject()
            .put("playlists", """[{"name":"Gece Modu","url":"https://music.youtube.com/playlist?list=PL999"}]""")
            .put("musicPlat", "\"ytmusic\"")
            .put("contacts", """[{"name":"Mert","phone":"0544 777 88 99","role":"arkadaş"}]""")
            .put("notes", """["Not bir"]""")
            .put("todos", """["Görev bir"]""")
            .put("homeworks", """["Kimya: Deney raporu"]""")
            .put("sched", """{"Salı":["11:00 Edebiyat"]}""")
            .put("cfg", """{"key":"$fakeSecret","model":"gemini-helium"}""")
            .toString()

        val strSnap = OzayContextParser.parseSnapshot(stringifiedJson, nowMs = 5678L)
        assertEquals("ytmusic", strSnap.musicPlat)
        assertEquals("Gece Modu", strSnap.playlists.single().name)
        assertEquals("Mert", strSnap.contacts.single().name)
        assertEquals(listOf("Not bir"), strSnap.notes)
        assertEquals(listOf("Görev bir"), strSnap.todos)
        assertEquals(listOf("Kimya: Deney raporu"), strSnap.homeworks)
        assertTrue(strSnap.sched.contains("Salı: 11:00 Edebiyat"))
        assertEquals("gemini-helium", strSnap.cfgModel)
        assertFalse(OzayContextParser.formatContextForPrompt(strSnap).contains(fakeSecret))

        // Malformed JSON resilience
        assertTrue(OzayContextParser.parseSnapshot(null).isEmpty())
        assertTrue(OzayContextParser.parseSnapshot("").isEmpty())
        assertTrue(OzayContextParser.parseSnapshot("{not valid json").isEmpty())
        assertTrue(OzayContextParser.parseSnapshot("""{"contacts":42,"cfg":"{bad","notes":false,"sched":123}""").isEmpty())
        val partialBad = OzayContextParser.parseSnapshot("""{"playlists":"[broken","contacts":42,"cfg":"{bad"}""")
        assertTrue(partialBad.contacts.isEmpty())
        assertEquals("", partialBad.cfgModel)
    }

    @Test
    fun findBestPlaylistSupportsTurkishFillersAccusativeCompactFuzzyAndPlatformTieBreak() {
        val playlists = listOf(
            OzayPlaylist("Sabah Enerjisi", "https://music.youtube.com/playlist?list=PL_MORNING", "ytmusic"),
            OzayPlaylist("Spor", "https://open.spotify.com/playlist/SP_GYM", "spotify"),
            OzayPlaylist("Spor", "https://music.youtube.com/playlist?list=YT_GYM", "ytmusic"),
            OzayPlaylist("Lo-Fi Odak", "https://open.spotify.com/playlist/SP_LOFI", "spotify")
        )

        // Exact
        assertEquals(
            "PL_MORNING",
            OzayContextParser.findBestPlaylist("Sabah Enerjisi", playlists)?.url?.substringAfter("list=")
        )
        // Turkish filler + accusative stripping
        assertEquals(
            "PL_MORNING",
            OzayContextParser.findBestPlaylist("sabah enerjisi listemi çal", playlists)?.url?.substringAfter("list=")
        )
        assertEquals(
            "SP_GYM",
            OzayContextParser.findBestPlaylist("spor playlistini aç", playlists, preferredPlatform = "spotify")?.url?.substringAfter("playlist/")
        )
        // Platform tie-break flips to ytmusic when preferredPlatform is ytmusic
        assertEquals(
            "YT_GYM",
            OzayContextParser.findBestPlaylist("spor playlistini aç", playlists, preferredPlatform = "ytmusic")?.url?.substringAfter("list=")
        )
        // Spaceless compact match
        assertEquals(
            "SP_LOFI",
            OzayContextParser.findBestPlaylist("lofiodak", playlists)?.url?.substringAfter("playlist/")
        )
        // Fuzzy typo match
        assertEquals(
            "PL_MORNING",
            OzayContextParser.findBestPlaylist("sabh enrjisi", playlists)?.url?.substringAfter("list=")
        )
        // Unrelated query returns null
        assertNull(OzayContextParser.findBestPlaylist("kapsamli kuantum fizigi dersi", playlists))
    }

    @Test
    fun mergeContactsDeduplicatesAndKeepsDistinctEntries() {
        val device = listOf(
            ContactMatcher.RawContact("Deniz Kaya", "+90 532 111 22 33"),
            ContactMatcher.RawContact("Barış", "0505 123 45 67")
        )
        val ozay = listOf(
            ContactMatcher.RawContact("deniz kaya", "05321112233"), // duplicate after fold + WA phone norm
            ContactMatcher.RawContact("Annem", "0532 111 22 33"), // distinct role alias, keep!
            ContactMatcher.RawContact("Zeynep", "0542 999 00 11") // distinct person, keep!
        )

        val merged = OzayContextParser.mergeContacts(device, ozay)
        assertEquals(4, merged.size)
        assertEquals(
            listOf("Deniz Kaya", "Barış", "Annem", "Zeynep"),
            merged.map { it.displayName }
        )
    }

    @Test
    fun formatContextForPromptMasksPhonesIncludesAllSectionsAndHandlesEmptySnapshot() {
        val emptyText = OzayContextParser.formatContextForPrompt(OzaySnapshot())
        assertTrue(emptyText.contains("Müzik Platformu: YouTube Music (ytmusic)"))
        assertTrue(emptyText.contains("Henüz senkronize edilmiş Özay verisi yok."))

        val snap = OzaySnapshot(
            playlists = listOf(OzayPlaylist("Yol Müzikleri", "https://open.spotify.com/playlist/ROAD1", "spotify")),
            musicPlat = "spotify",
            contacts = listOf(OzayContact("Elif", "0530 123 45 67", "kuzen")),
            notes = listOf("Pasaport yenile"),
            todos = listOf("Fatura öde"),
            homeworks = listOf("Tarih: Sunum hazırla"),
            sched = "Çarşamba: 13:00 Biyoloji"
        )
        val text = OzayContextParser.formatContextForPrompt(snap)
        assertTrue(text.contains("Spotify (spotify)"))
        assertTrue(text.contains("Yol Müzikleri | spotify | https://open.spotify.com/playlist/ROAD1"))
        assertTrue(text.contains("Elif (kuzen)"))
        assertTrue(text.contains("4567"))
        assertFalse(text.contains("123 45 67"))
        assertTrue(text.contains("Pasaport yenile"))
        assertTrue(text.contains("Fatura öde"))
        assertTrue(text.contains("Tarih: Sunum hazırla"))
        assertTrue(text.contains("Çarşamba: 13:00 Biyoloji"))
    }

    @Test
    fun modelChainIsExactFourModelListAndParserReadsIntentRouterFields() {
        assertEquals(
            listOf(
                "gemini-3.8-flash",
                "gemini-helium",
                "gemini-3.6-flash",
                "gemini-3.5-flash-lite"
            ),
            ModelChainExecutor.MODEL_CHAIN
        )

        val ansFallback = AgentActionParser.parseStrict(
            """{"action":"answer_from_ozay","params":{},"reply":"Yarın ilk ders Matematik."}"""
        )
        assertEquals("answer_from_ozay", ansFallback.action)
        assertEquals("Yarın ilk ders Matematik.", ansFallback.reply)
        assertEquals("Yarın ilk ders Matematik.", ansFallback.answer)

        val ansExplicit = AgentActionParser.parseStrict(
            """{"action":"answer_from_ozay","params":{"answer":"İki ödevin var."},"reply":"Kısa özet"}"""
        )
        assertEquals("İki ödevin var.", ansExplicit.answer)
        assertEquals("Kısa özet", ansExplicit.reply)

        val pl1 = AgentActionParser.parseStrict(
            """{"action":"open_playlist","params":{"name":"Spor","platform":"spotify","url":"https://open.spotify.com/playlist/SP1","query":"spor muzik"},"reply":"Açılıyor"}"""
        )
        assertEquals("Spor", pl1.playlistName)
        assertEquals("spotify", pl1.platform)
        assertEquals("https://open.spotify.com/playlist/SP1", pl1.url)
        assertEquals("spor muzik", pl1.query)
        assertEquals("Açılıyor", pl1.reply)

        val pl2 = AgentActionParser.parseStrict(
            """{"action":"play_music","params":{"playlist_name":"Yol"}}"""
        )
        assertEquals("Yol", pl2.playlistName)

        val pl3 = AgentActionParser.parseStrict(
            """{"action":"open_playlist","params":{"playlist":"Gece"}}"""
        )
        assertEquals("Gece", pl3.playlistName)
    }

    @Test
    fun routeIntentWithApiKeyIsTextOnlyFailsOver503Then429Then200AndRoutesCoreActions() {
        val secretLeaker = "SYNTHETIC_LEAK_GUARD_VALUE_001"
        val ozay = OzayContextParser.parseSnapshot(
            JSONObject()
                .put("musicPlat", "spotify")
                .put(
                    "playlists",
                    JSONArray().put(
                        JSONObject()
                            .put("name", "Sabah Enerjisi")
                            .put("url", "https://open.spotify.com/playlist/PL_MORNING")
                    )
                )
                .put("homeworks", JSONArray().put("Matematik sayfa 12"))
                .put("cfg", JSONObject().put("key", secretLeaker).put("model", "gemini-3.8-flash"))
                .toString()
        )

        val origBase = GeminiAgentClient.apiBaseUrl
        val server = MockGeminiServer { model, _, _ ->
            when (model) {
                "gemini-3.8-flash" -> 503 to """{"error":{"code":503,"message":"Overloaded"}}"""
                "gemini-helium" -> 429 to """{"error":{"code":429,"message":"Rate limited"}}"""
                "gemini-3.6-flash" -> 200 to wrapCandidateText(
                    """{"action":"open_playlist","params":{"playlist_name":"Sabah Enerjisi","platform":"spotify","url":"https://open.spotify.com/playlist/PL_MORNING"},"reply":"Sabah Enerjisi açılıyor."}"""
                )
                else -> 500 to """{"error":{"message":"unexpected model $model"}}"""
            }
        }
        try {
            GeminiAgentClient.apiBaseUrl = "http://127.0.0.1:${server.port}/v1beta/models"
            val session = ModelChainSession(ModelChainExecutor.MODEL_CHAIN)
            val action = GeminiAgentClient.routeIntentWithApiKey(
                apiKey = "unit-test-dummy-token",
                goal = "Sabah enerjisi listemi çal",
                ozayContext = ozay,
                installedAppNames = listOf("Spotify", "WhatsApp"),
                modelSession = session,
                sleepFn = {}
            )

            assertEquals("open_playlist", action.action)
            assertEquals("Sabah Enerjisi", action.playlistName)
            assertEquals("spotify", action.platform)
            assertEquals(
                listOf("gemini-3.8-flash", "gemini-helium", "gemini-3.6-flash"),
                server.recorded.map { it.first }
            )
            assertEquals("gemini-3.6-flash", session.currentModel)

            // Verify request payload is text-only, low-latency config, includes Özay context, leaks no cfg.key
            val reqJson = JSONObject(server.recorded.first().second)
            assertFalse(server.recorded.first().second.contains("inline_data"))
            assertFalse(server.recorded.first().second.contains(secretLeaker))
            val genCfg = reqJson.getJSONObject("generationConfig")
            assertEquals(512, genCfg.getInt("maxOutputTokens"))
            assertEquals(0.05, genCfg.getDouble("temperature"), 1e-6)
            val promptText = reqJson
                .getJSONArray("contents")
                .getJSONObject(0)
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
            assertTrue(promptText.contains("Sabah Enerjisi"))
            assertTrue(promptText.contains("Matematik sayfa 12"))
            assertTrue(promptText.contains("Spotify"))
        } finally {
            GeminiAgentClient.apiBaseUrl = origBase
            server.stop()
        }

        // Verify routing responses for core actions via loopback HTTP
        val actionCases = listOf(
            "call_contact" to """{"action":"call_contact","params":{"contact":"Annem"},"reply":"Annem aranıyor."}""",
            "whatsapp_send" to """{"action":"whatsapp_send","params":{"contact":"Deniz","text":"Selam"},"reply":"Hazır."}""",
            "open_playlist" to """{"action":"open_playlist","params":{"name":"Spor","platform":"ytmusic"},"reply":"Açılıyor."}""",
            "play_music" to """{"action":"play_music","params":{"query":"Lo-Fi","platform":"spotify"},"reply":"Çalıyor."}""",
            "answer_from_ozay" to """{"action":"answer_from_ozay","params":{"answer":"Matematik ödevin var."},"reply":"Matematik ödevin var."}""",
            "save_screenshot" to """{"action":"save_screenshot","params":{},"reply":"Kaydediliyor."}"""
        )
        for ((expectedName, jsonReply) in actionCases) {
            val caseServer = MockGeminiServer { _, _, _ -> 200 to wrapCandidateText(jsonReply) }
            try {
                GeminiAgentClient.apiBaseUrl = "http://127.0.0.1:${caseServer.port}/v1beta/models"
                val act = GeminiAgentClient.routeIntentWithApiKey(
                    apiKey = "unit-test-dummy-token",
                    goal = "test $expectedName",
                    ozayContext = ozay,
                    sleepFn = {}
                )
                assertEquals(expectedName, act.action)
                assertNotNull(act.reply)
            } finally {
                GeminiAgentClient.apiBaseUrl = origBase
                caseServer.stop()
            }
        }
    }

    @Test
    fun staticInvariantsMatchFocusedIntentRouterRequirements() {
        val mainActivity = readSourceFile("app/src/main/java/com/emr9402/ozayskydive/MainActivity.kt")
        assertTrue(mainActivity.contains("""addJavascriptInterface(OzayBridge(), "OzayBridge")"""))
        for (key in listOf("playlists", "musicPlat", "contacts", "notes", "todos", "homeworks", "sched", "cfg")) {
            assertTrue("MainActivity.kt missing localStorage key '$key'", mainActivity.contains("'$key'"))
        }

        val service = readSourceFile("app/src/main/java/com/emr9402/ozayskydive/OzayAccessibilityService.kt")
        assertFalse("Service must not call takeScreenshot(", service.contains("takeScreenshot("))
        assertTrue(service.contains("GLOBAL_ACTION_TAKE_SCREENSHOT"))
        assertTrue(service.contains("""hint = "Komut yaz...""""))
        assertTrue(service.contains("private fun clearAnnotations() = Unit"))
        assertTrue(service.contains("private fun removeAnnotationOverlay() = Unit"))
        assertFalse(service.contains("annotationOverlayView"))
        assertFalse(service.contains("addView(annotation"))

        val geminiClient = readSourceFile("app/src/main/java/com/emr9402/ozayskydive/GeminiAgentClient.kt")
        assertTrue(geminiClient.contains("""getBoolean("tts_enabled", false)"""))
    }
}
