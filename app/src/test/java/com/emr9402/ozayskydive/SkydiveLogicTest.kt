package com.emr9402.ozayskydive

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class SkydiveLogicTest {

    private val sampleContacts = listOf(
        ContactMatcher.RawContact("KisiAlfa", "0532 111 12 34"),
        ContactMatcher.RawContact("Ornek Bir", "+90 533 222 33 44"),
        ContactMatcher.RawContact("Ornek Iki", "0534 555 66 77"),
        ContactMatcher.RawContact("Guney Test", "0535 888 99 00"),
        ContactMatcher.RawContact("Masa Kayit", "0536 123 45 67"),
        ContactMatcher.RawContact("Kasa Kayit", "0537 234 56 78"),
        ContactMatcher.RawContact("Ab", "0538 345 67 89"),
        ContactMatcher.RawContact("Abakus Destek", "0539 456 78 90"),
        ContactMatcher.RawContact("Özgür Şehir", "0542 000 11 22"),
        ContactMatcher.RawContact("İşık Çınar", "0543 333 44 55"),
        ContactMatcher.RawContact("İşık Çınar", "+905433334455"),
        ContactMatcher.RawContact("Birim", "0544 111 22 33"),
        ContactMatcher.RawContact("Birim", "0544 999 88 77")
    )

    @Test
    fun exactAndTurkishFoldedMatch() {
        val res1 = ContactMatcher.matchContacts("kisialfa", sampleContacts)
        assertTrue(res1 is ContactMatcher.ContactMatchResult.ExactSingle)
        assertEquals("KisiAlfa", (res1 as ContactMatcher.ContactMatchResult.ExactSingle).candidate.displayName)
        assertEquals("905321111234", res1.candidate.normalizedPhone)

        val res2 = ContactMatcher.matchContacts("ozgur sehir", sampleContacts)
        assertTrue(res2 is ContactMatcher.ContactMatchResult.ExactSingle)
        assertEquals("Özgür Şehir", (res2 as ContactMatcher.ContactMatchResult.ExactSingle).candidate.displayName)

        val res3 = ContactMatcher.matchContacts("ornek bir", sampleContacts)
        assertTrue(res3 is ContactMatcher.ContactMatchResult.ExactSingle)
        assertEquals("Ornek Bir", (res3 as ContactMatcher.ContactMatchResult.ExactSingle).candidate.displayName)
    }

    @Test
    fun rejectsShortReverseContainsAndMidWordContains() {
        assertEquals(ContactMatcher.ContactMatchResult.NotFound, ContactMatcher.matchContacts("K", sampleContacts))
        assertEquals(ContactMatcher.ContactMatchResult.NotFound, ContactMatcher.matchContacts("sial", sampleContacts))
        assertEquals(ContactMatcher.ContactMatchResult.NotFound, ContactMatcher.matchContacts("alfa", sampleContacts))
        assertEquals(ContactMatcher.ContactMatchResult.NotFound, ContactMatcher.matchContacts("z", sampleContacts))
    }

    @Test
    fun rejectsLowSimilarityAndShortFuzzyQueries() {
        // "Kuzey" vs "Guney" similarity is 3/5 = 0.60 < 0.80
        val lowSimFive = ContactMatcher.matchContacts(
            "Kuzey",
            listOf(ContactMatcher.RawContact("Guney", "05321112233"))
        )
        assertEquals(ContactMatcher.ContactMatchResult.NotFound, lowSimFive)

        // "Masa" vs "Kasa" similarity is 3/4 = 0.75 < 0.80
        val lowSimFour = ContactMatcher.matchContacts(
            "Masa",
            listOf(ContactMatcher.RawContact("Kasa", "05321112233"))
        )
        assertEquals(ContactMatcher.ContactMatchResult.NotFound, lowSimFour)

        // < 4 char query must NOT fuzzy match "Abakus"
        val shortNonFuzzy = ContactMatcher.matchContacts(
            "Abx",
            listOf(ContactMatcher.RawContact("Abakus", "05321112233"))
        )
        assertEquals(ContactMatcher.ContactMatchResult.NotFound, shortNonFuzzy)

        // "Ab" exact-matches "Ab" only, NOT "Abakus Destek" (single-token prefix requires >= 3 chars)
        val shortExact = ContactMatcher.matchContacts("Ab", sampleContacts)
        assertTrue(shortExact is ContactMatcher.ContactMatchResult.ExactSingle)
        assertEquals("Ab", (shortExact as ContactMatcher.ContactMatchResult.ExactSingle).candidate.displayName)
    }

    @Test
    fun acceptsHighSimilarityTypoForFourPlusChars() {
        val res = ContactMatcher.matchContacts("KisiAlfaa", sampleContacts)
        assertTrue(res is ContactMatcher.ContactMatchResult.ExactSingle)
        assertEquals("KisiAlfa", (res as ContactMatcher.ContactMatchResult.ExactSingle).candidate.displayName)
    }

    @Test
    fun ambiguousCandidatesDeduplicationAndDistinctNumbers() {
        val multiOrnek = ContactMatcher.matchContacts("Ornek", sampleContacts)
        assertTrue(multiOrnek is ContactMatcher.ContactMatchResult.Ambiguous)
        assertEquals(2, (multiOrnek as ContactMatcher.ContactMatchResult.Ambiguous).candidates.size)

        // Duplicate same number collapsed into single entry
        val dedupIsik = ContactMatcher.matchContacts("isik cinar", sampleContacts)
        assertTrue(dedupIsik is ContactMatcher.ContactMatchResult.ExactSingle)
        assertEquals("İşık Çınar", (dedupIsik as ContactMatcher.ContactMatchResult.ExactSingle).candidate.displayName)

        // Distinct phone numbers for same name remain Ambiguous so user can pick
        val multiBirim = ContactMatcher.matchContacts("Birim", sampleContacts)
        assertTrue(multiBirim is ContactMatcher.ContactMatchResult.Ambiguous)
        assertEquals(2, (multiBirim as ContactMatcher.ContactMatchResult.Ambiguous).candidates.size)
    }

    @Test
    fun phoneNormalizationAndLast4() {
        assertEquals("905321111234", ContactMatcher.normalizePhoneForWhatsApp("0532 111 12 34"))
        assertEquals("905321111234", ContactMatcher.normalizePhoneForWhatsApp("5321111234"))
        assertEquals("905321111234", ContactMatcher.normalizePhoneForWhatsApp("+90 532 111 12 34"))
        assertEquals("***1234", ContactMatcher.formatLast4("0532 111 12 34"))
        assertEquals("123", ContactMatcher.formatLast4("123"))

        val directPhone = ContactMatcher.matchContacts("+90 532 111 12 34", sampleContacts)
        assertTrue(directPhone is ContactMatcher.ContactMatchResult.ExactSingle)
        assertEquals("905321111234", (directPhone as ContactMatcher.ContactMatchResult.ExactSingle).candidate.normalizedPhone)
    }

    @Test
    fun safeUiLabelMatching() {
        assertTrue(ContactMatcher.matchesUiLabelSafely("KisiAlfa", "KisiAlfa"))
        assertTrue(ContactMatcher.matchesUiLabelSafely("grup a", "Grup A (12 üye)"))
        assertTrue(ContactMatcher.matchesUiLabelSafely("KisiAlfaa", "KisiAlfa"))
        assertTrue(ContactMatcher.matchesUiLabelSafely("kisi", "KisiAlfa"))
        assertFalse(ContactMatcher.matchesUiLabelSafely("sial", "KisiAlfa"))
        assertFalse(ContactMatcher.matchesUiLabelSafely("k", "Ornek Bir"))
        assertFalse(ContactMatcher.matchesUiLabelSafely("Kuzey", "Guney"))
    }

    @Test
    fun selfCorrectionAndTurkishIndexStability() {
        assertEquals("Instagram aç", TurkishText.resolveSelfCorrection("WhatsApp aç... ahh pardon Instagram aç"))
        assertEquals("YouTube aç", TurkishText.resolveSelfCorrection("Instagram aç yok YouTube aç"))
        assertEquals("Spotify aç", TurkishText.resolveSelfCorrection("TikTok aç hayır Spotify aç"))
        assertEquals("geri git", TurkishText.resolveSelfCorrection("ana ekrana dön dur geri git"))
        assertEquals("Ayarları aç", TurkishText.resolveSelfCorrection("Kamera aç vazgeçtim Ayarları aç"))
        assertEquals("Kanal ara", TurkishText.resolveSelfCorrection("Müzik değil Kanal ara"))
        // Dotted uppercase İ index stability test
        assertEquals("İşık'ı ara", TurkishText.resolveSelfCorrection("İİİ Birim değil İşık'ı ara"))
    }

    @Test
    fun phoneticFixesAndAccusativeStripping() {
        assertEquals("Elraenn", TurkishText.fixSpeechTypos("elraen"))
        assertEquals("Elraenn", TurkishText.fixSpeechTypos("elran"))
        assertEquals("Elraenn", TurkishText.fixSpeechTypos("elren"))
        assertEquals("YouTube aç", TurkishText.fixSpeechTypos("yutup aç"))
        assertEquals("YouTube'da ara", TurkishText.fixSpeechTypos("yutub'da ara"))
        assertEquals("Spotify çal", TurkishText.fixSpeechTypos("spoti çal"))
        assertEquals("Spotify aç", TurkishText.fixSpeechTypos("spotifay aç"))
        assertEquals("WhatsApp aç", TurkishText.fixSpeechTypos("vatsap aç"))
        assertEquals("Instagram aç", TurkishText.fixSpeechTypos("instigram aç"))

        assertEquals("WhatsApp", TurkishText.stripTurkishAccusative("WhatsApp'ı"))
        assertEquals("YouTube", TurkishText.stripTurkishAccusative("YouTube'u"))
        assertEquals("kamera", TurkishText.stripTurkishAccusative("kamerayı"))
        assertEquals("galeri", TurkishText.stripTurkishAccusative("galeriyi"))
        assertEquals("ayarlar", TurkishText.stripTurkishAccusative("ayarları"))
    }

    @Test
    fun modelSanitizationReplacesLegacyModels() {
        assertEquals("gemini-3.5-flash-lite", GeminiAgentClient.sanitizeModel(""))
        assertEquals("gemini-3.5-flash-lite", GeminiAgentClient.sanitizeModel(null))
        assertEquals("gemini-3.5-flash-lite", GeminiAgentClient.sanitizeModel("gemini-1.5-flash"))
        assertEquals("gemini-3.5-flash-lite", GeminiAgentClient.sanitizeModel("gemini-2.0-flash-exp"))
        assertEquals("gemini-3.5-flash-lite", GeminiAgentClient.sanitizeModel("gemini-2.5-pro"))
        assertEquals("gemini-3.5-flash-lite", GeminiAgentClient.sanitizeModel("models/gemini-2.0-flash"))
        assertEquals("gemini-3.5-flash-lite", GeminiAgentClient.sanitizeModel("models/gemini-2.5-flash"))
        assertEquals("gemini-3.5-flash-lite", GeminiAgentClient.sanitizeModel("models/gemini-3.5-flash-lite"))
        assertEquals("gemini-3.5-pro", GeminiAgentClient.sanitizeModel("gemini-3.5-pro"))
    }

    @Test
    fun voiceConfirmKeywordsAndCancelSafety() {
        val confirmWords = listOf("gönder", "yolla", "evet", "tamam", "onayla", "olur", "ara", "at")
        for (w in confirmWords) {
            assertEquals("Expected CONFIRM for '$w'", VoiceConfirmDecision.CONFIRM, VoiceConfirmParser.parseConfirmDecision(w))
        }

        val cancelWords = listOf("iptal", "hayır", "yok", "vazgeç", "dur", "gönderme", "arama")
        for (w in cancelWords) {
            assertEquals("Expected CANCEL for '$w'", VoiceConfirmDecision.CANCEL, VoiceConfirmParser.parseConfirmDecision(w))
        }

        assertEquals(VoiceConfirmDecision.CANCEL, VoiceConfirmParser.parseConfirmDecision("evet iptal"))
        assertEquals(VoiceConfirmDecision.CANCEL, VoiceConfirmParser.parseConfirmDecision("tamam gönderme"))
        assertEquals(VoiceConfirmDecision.CANCEL, VoiceConfirmParser.parseConfirmDecision("hayır arama"))
        assertEquals(VoiceConfirmDecision.NONE, VoiceConfirmParser.parseConfirmDecision("bugün hava nasıl"))
        assertEquals(VoiceConfirmDecision.NONE, VoiceConfirmParser.parseConfirmDecision(""))
    }

    @Test
    fun candidateVoiceSelectionTests() {
        val candidates = listOf(
            ContactMatcher.ContactCandidate("Ornek BirinciSoyad", "0532 111 1001", "905321111001", 1, 0.96),
            ContactMatcher.ContactCandidate("Ornek IkinciSoyad", "0532 222 2002", "905322222002", 1, 0.96),
            ContactMatcher.ContactCandidate("Ornek UcuncuSoyad", "0532 333 3003", "905323333003", 1, 0.96)
        )

        // Ordinals
        assertEquals(
            CandidateVoiceResult.Selected(candidates[0]),
            VoiceConfirmParser.parseCandidateChoice("birinci", candidates)
        )
        assertEquals(
            CandidateVoiceResult.Selected(candidates[1]),
            VoiceConfirmParser.parseCandidateChoice("ikinci", candidates)
        )
        assertEquals(
            CandidateVoiceResult.Selected(candidates[2]),
            VoiceConfirmParser.parseCandidateChoice("üçüncü", candidates)
        )
        assertEquals(
            CandidateVoiceResult.Selected(candidates[1]),
            VoiceConfirmParser.parseCandidateChoice("iki numara", candidates)
        )
        // Out-of-range ordinal
        assertEquals(
            CandidateVoiceResult.None,
            VoiceConfirmParser.parseCandidateChoice("dördüncü", candidates)
        )
        // Distinctive surname/token match
        assertEquals(
            CandidateVoiceResult.Selected(candidates[1]),
            VoiceConfirmParser.parseCandidateChoice("IkinciSoyad", candidates)
        )
        // Ambiguous shared first name must NOT pick randomly
        assertEquals(
            CandidateVoiceResult.None,
            VoiceConfirmParser.parseCandidateChoice("Ornek", candidates)
        )
        // Last 4 digits match
        assertEquals(
            CandidateVoiceResult.Selected(candidates[2]),
            VoiceConfirmParser.parseCandidateChoice("3003", candidates)
        )
        // Cancel word cancels candidate selection
        assertEquals(
            CandidateVoiceResult.Cancel,
            VoiceConfirmParser.parseCandidateChoice("iptal", candidates)
        )
    }

    @Test
    fun updateCheckerTagParsingTests() {
        assertEquals(18, UpdateChecker.parseVersionCodeFromTag("v3.18"))
        assertEquals(25, UpdateChecker.parseVersionCodeFromTag("V3.25"))
        assertEquals(10, UpdateChecker.parseVersionCodeFromTag("3.10"))
        assertEquals(12, UpdateChecker.parseVersionCodeFromTag("v12"))
        assertEquals(null, UpdateChecker.parseVersionCodeFromTag(""))
        assertEquals(null, UpdateChecker.parseVersionCodeFromTag("latest"))
        assertEquals(null, UpdateChecker.parseVersionCodeFromTag("beta-rc"))
    }

    @Test
    fun updateCheckerReleaseJsonTests() {
        val preferredJson = """
            {
              "tag_name": "v3.22",
              "draft": false,
              "prerelease": false,
              "body": "Hata düzeltmeleri\nPerformans artışı",
              "assets": [
                {"name": "checksums.txt", "browser_download_url": "https://example.com/checksums.txt", "size": 120},
                {"name": "other-debug.apk", "browser_download_url": "https://example.com/other.apk", "size": 5000000},
                {"name": "ozay-skydive.apk", "browser_download_url": "https://example.com/ozay-skydive.apk", "size": 6123456}
              ]
            }
        """.trimIndent()
        val parsed = UpdateChecker.parseLatestReleaseJson(preferredJson)
        assertTrue(parsed != null)
        assertEquals("v3.22", parsed!!.tagName)
        assertEquals(22, parsed.versionCode)
        assertEquals("ozay-skydive.apk", parsed.apkName)
        assertEquals("https://example.com/ozay-skydive.apk", parsed.apkDownloadUrl)
        assertEquals(6123456L, parsed.apkSizeBytes)

        val fallbackJson = """
            {
              "tag_name": "v3.23",
              "draft": false,
              "prerelease": false,
              "assets": [
                {"name": "custom-build.apk", "browser_download_url": "https://example.com/custom-build.apk", "size": 4000000}
              ]
            }
        """.trimIndent()
        val fallback = UpdateChecker.parseLatestReleaseJson(fallbackJson)
        assertEquals("custom-build.apk", fallback?.apkName)
        assertEquals(23, fallback?.versionCode)

        val draftJson = """{"tag_name":"v3.99","draft":true,"prerelease":false,"assets":[{"name":"ozay-skydive.apk","browser_download_url":"https://example.com/a.apk","size":100}]}"""
        assertEquals(null, UpdateChecker.parseLatestReleaseJson(draftJson))

        val preJson = """{"tag_name":"v3.99","draft":false,"prerelease":true,"assets":[{"name":"ozay-skydive.apk","browser_download_url":"https://example.com/a.apk","size":100}]}"""
        assertEquals(null, UpdateChecker.parseLatestReleaseJson(preJson))

        val noApkJson = """{"tag_name":"v3.99","draft":false,"prerelease":false,"assets":[{"name":"notes.txt","browser_download_url":"https://example.com/n.txt","size":100}]}"""
        assertEquals(null, UpdateChecker.parseLatestReleaseJson(noApkJson))
    }

    @Test
    fun normalizedCoordsRoundtripAndClamping() {
        assertEquals(540, NormalizedCoords.toPixelX(500, 1080))
        assertEquals(1968, NormalizedCoords.toPixelY(820, 2400))
        assertEquals(1, NormalizedCoords.toPixelX(-20, 1080))
        assertEquals(1079, NormalizedCoords.toPixelX(1200, 1080))
        assertEquals(500, NormalizedCoords.toNormX(540, 1080))
        assertEquals(820, NormalizedCoords.toNormY(1968, 2400))
        assertEquals(0, NormalizedCoords.toNormX(-10, 1080))
        assertEquals(1000, NormalizedCoords.toNormY(3000, 2400))
    }

    @Test
    fun screenFrameAnalyzerDetectsSecureBlackAndHashesGrid() {
        val blackFrame = IntArray(256) { 0xFF000000.toInt() }
        assertTrue(ScreenFrameAnalyzer.isLikelySecureBlackFrame(blackFrame))

        val darkNoiseFrame = IntArray(256) { 0xFF040506.toInt() }
        assertTrue(ScreenFrameAnalyzer.isLikelySecureBlackFrame(darkNoiseFrame))

        val normalFrame = IntArray(256) { i ->
            val v = (i * 1) and 0xFF
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        assertFalse(ScreenFrameAnalyzer.isLikelySecureBlackFrame(normalFrame))
        assertFalse(ScreenFrameAnalyzer.isLikelySecureBlackFrame(IntArray(0)))

        val g1 = IntArray(16) { it * 16 }
        val g2 = IntArray(16) { (it * 16 + 3).coerceAtMost(255) }
        val g3 = IntArray(16) { 255 - it * 16 }
        assertEquals(ScreenFrameAnalyzer.computeVisualGridHash(g1), ScreenFrameAnalyzer.computeVisualGridHash(g2))
        assertFalse(ScreenFrameAnalyzer.computeVisualGridHash(g1) == ScreenFrameAnalyzer.computeVisualGridHash(g3))
    }

    @Test
    fun loopGuardTracksWarningsAndBlocksRepeatedActions() {
        val guard = LoopGuard()
        assertEquals(0, guard.observeScreen("sigA"))
        assertEquals(null, guard.buildStuckWarning("tap_id(1)"))
        guard.recordAction("tap_id:1")

        assertEquals(1, guard.observeScreen("sigA"))
        assertEquals(null, guard.buildStuckWarning("tap_id(1)"))
        assertTrue(guard.shouldBlockRepeatedAction("tap_id:1"))
        assertFalse(guard.shouldBlockRepeatedAction("swipe:up"))
        guard.recordAction("tap_id:1")

        assertEquals(2, guard.observeScreen("sigA"))
        assertTrue(guard.buildStuckWarning("tap_id(1)") != null)
        assertTrue(guard.shouldBlockRepeatedAction("tap_id:1"))
        assertFalse(guard.shouldBlockRepeatedAction("swipe:up"))

        // Changing screen resets guard
        assertEquals(0, guard.observeScreen("sigB"))
        assertEquals(null, guard.buildStuckWarning("swipe:up"))
        assertFalse(guard.shouldBlockRepeatedAction("tap_id:1"))
    }

    @Test
    fun sensitiveActionGuardPreventsUnsafeTapsWithoutFalsePositives() {
        assertTrue(SensitiveActionGuard.getSensitiveReason("Satın al", "", "com.shop.app", false) != null)
        assertTrue(SensitiveActionGuard.getSensitiveReason("Öde", "", "com.bank.app", false) != null)
        assertTrue(SensitiveActionGuard.getSensitiveReason("Sil", "", "com.app.notes", false) != null)
        assertTrue(SensitiveActionGuard.getSensitiveReason("Kalıcı sil", "", "com.app.files", false) != null)
        assertTrue(SensitiveActionGuard.getSensitiveReason("Gönder", "com.whatsapp:id/send", "com.whatsapp", false) != null)
        assertTrue(SensitiveActionGuard.getSensitiveReason("Normal buton", "", "com.example", true) != null)
        assertTrue(SensitiveActionGuard.getSensitiveReason("", "com.google.android.dialer:id/dialpad_floating_action_button", "com.google.android.dialer", false) != null)

        // Must NOT false-trigger on safe words / substrings
        assertEquals(null, SensitiveActionGuard.getSensitiveReason("Profil", "", "com.social.app", false))
        assertEquals(null, SensitiveActionGuard.getSensitiveReason("Ayarlar", "", "com.android.settings", false))
        assertEquals(null, SensitiveActionGuard.getSensitiveReason("Teslimat", "", "com.shop.app", false))
        assertEquals(null, SensitiveActionGuard.getSensitiveReason("Ara", "search_bar", "com.android.settings", false))
        assertEquals(null, SensitiveActionGuard.getSensitiveReason("Silah", "", "com.game.app", false))
    }

    @Test
    fun agentActionParserCoversCompletePhoneActionSuite() {
        val tapId = AgentActionParser.parse("""```json
{"action":"tap_id","id":12,"speak":"Tıklanıyor"}
```""")
        assertEquals("tap_id", tapId.action)
        assertEquals(12, tapId.id)

        val tapLegacy = AgentActionParser.parse("""{"action":"tap","x":540,"y":820}""")
        assertEquals("tap_xy", tapLegacy.action)
        assertEquals(540, tapLegacy.x)
        assertEquals(820, tapLegacy.y)

        val longId = AgentActionParser.parse("""{"action":"long_press_id","id":7}""")
        assertEquals("long_press_id", longId.action)
        assertEquals(7, longId.id)

        val dbl = AgentActionParser.parse("""{"action":"double_tap_xy","x":250,"y":600}""")
        assertEquals("double_tap_xy", dbl.action)

        val swipeCustom = AgentActionParser.parse("""{"action":"swipe","x1":500,"y1":800,"x2":500,"y2":200}""")
        assertEquals("swipe", swipeCustom.action)
        assertEquals(800, swipeCustom.y1)
        assertEquals(200, swipeCustom.y2)

        val vol = AgentActionParser.parse("""{"action":"set_volume","stream":"media","mode":"set","level":65}""")
        assertEquals("set_volume", vol.action)
        assertEquals("media", vol.stream)
        assertEquals(65, vol.level)

        val torch = AgentActionParser.parse("""{"action":"toggle_flashlight","state":"on"}""")
        assertEquals("toggle_flashlight", torch.action)
        assertEquals("on", torch.state)

        val media = AgentActionParser.parse("""{"action":"media_control","command":"next"}""")
        assertEquals("media_control", media.action)
        assertEquals("next", media.command)

        val settings = AgentActionParser.parse("""{"action":"open_settings","setting":"internet_panel"}""")
        assertEquals("open_settings", settings.action)
        assertEquals("internet_panel", settings.setting)

        val alarm = AgentActionParser.parse("""{"action":"set_alarm","hour":7,"minute":30,"label":"Uyan"}""")
        assertEquals("set_alarm", alarm.action)
        assertEquals(7, alarm.hour)
        assertEquals(30, alarm.minute)
        assertEquals("Uyan", alarm.label)

        val timer = AgentActionParser.parse("""{"action":"set_timer","minutes":5,"label":"Çay"}""")
        assertEquals("set_timer", timer.action)
        assertEquals(300, timer.seconds)
        assertEquals("Çay", timer.label)

        val sms = AgentActionParser.parse("""{"action":"sms_send","contact":"Ornek","message":"Selam","auto_send":true}""")
        assertEquals("sms_send", sms.action)
        assertEquals("Ornek", sms.contact)
        assertEquals("Selam", sms.text)
        assertTrue(sms.autoSend)

        val ask = AgentActionParser.parse("""{"action":"ask_user","question":"Hangi saate kurayım?"}""")
        assertEquals("ask_user", ask.action)
        assertEquals("Hangi saate kurayım?", ask.question)

        assertEquals("quick_settings", AgentActionParser.parse("""{"action":"quick_settings"}""").action)
        assertEquals("lock_screen", AgentActionParser.parse("""{"action":"lock_screen"}""").action)
        assertEquals("save_screenshot", AgentActionParser.parse("""{"action":"save_screenshot"}""").action)
        assertEquals("clear_text", AgentActionParser.parse("""{"action":"clear_text","id":3}""").action)
        assertEquals("type_text", AgentActionParser.parse("""{"action":"type","text":"merhaba"}""").action)
    }

    @Test
    fun somFormatterAndHashGeneration() {
        val nodes = listOf(
            SomNode(1, 0, 0, 100, 50, 50, 25, 46, 10, "Ayarlar", "btn_settings", clickable = true, editable = false, scrollable = false, checkable = false, checked = false),
            SomNode(2, 10, 100, 500, 180, 255, 140, 236, 58, "Ara", "search_input", clickable = true, editable = true, scrollable = false, checkable = false, checked = false)
        )
        val formatted = SomFormatter.formatForPrompt(nodes, listOf("Hoş geldiniz"))
        assertTrue(formatted.contains("[1] (46,10|click,id=btn_settings) Ayarlar"))
        assertTrue(formatted.contains("[2] (236,58|edit,click,id=search_input) Ara"))
        assertTrue(formatted.contains("Metinler: Hoş geldiniz"))

        val h1 = SomFormatter.computeUiHash("com.test", nodes, listOf("Hoş geldiniz"))
        val h2 = SomFormatter.computeUiHash("com.test", nodes, listOf("Hoş geldiniz"))
        val h3 = SomFormatter.computeUiHash("com.other", nodes, listOf("Hoş geldiniz"))
        assertEquals(h1, h2)
        assertFalse(h1 == h3)
    }

    @Test
    fun plannerSchemaWithNestedParamsAndNullSafety() {
        val raw = """
            İşte sonraki adım {örnek not}:
            ```json
            {
              "plan": ["Uygulamayı aç", "Ekran görüntüsü al", "WhatsApp ile paylaş"],
              "thought": "Hedef ekran açık, görüntü almalıyım {hazır}.",
              "step_label": "Ekran görüntüsü kaydediliyor",
              "action": "capture_shot",
              "params": {
                "save_to_gallery": true,
                "caption": null,
                "contact_name": null
              }
            }
            ```
            Ekstra metin } burada bitiyor.
        """.trimIndent()
        val shot = AgentActionParser.parseStrict(raw)
        assertEquals("capture_shot", shot.action)
        assertTrue(shot.saveToGallery)
        assertEquals("", shot.caption)
        assertEquals("", shot.contact)
        assertEquals(3, shot.plan.size)
        assertEquals("Ekran görüntüsü kaydediliyor", shot.stepLabel)
        assertEquals("Ekran görüntüsü kaydediliyor", shot.speak)
        assertTrue(shot.thought.contains("{hazır}"))

        val share = AgentActionParser.parseStrict(
            """{"plan":["Paylaş"],"thought":"Gönderim açılıyor","step_label":"Paylaşılıyor","action":"share_last_shot","params":{"app":"whatsapp","contact_name":"KisiAlfa","caption":"Bak bunu"}}"""
        )
        assertEquals("share_last_shot", share.action)
        assertEquals("whatsapp", share.app)
        assertEquals("KisiAlfa", share.contact)
        assertEquals("Bak bunu", share.caption)

        val alias = AgentActionParser.parseStrict("""{"action":"take_screenshot","params":{}}""")
        assertEquals("capture_shot", alias.action)

        // Strict parsing must throw JSONException on malformed or missing action
        try {
            AgentActionParser.parseStrict("sadece düz metin, json yok")
            fail("Expected JSONException for non-JSON output")
        } catch (_: JSONException) {
            // expected
        }
        try {
            AgentActionParser.parseStrict("""{"plan":["a"],"thought":"no action"}""")
            fail("Expected JSONException for missing action")
        } catch (_: JSONException) {
            // expected
        }
    }

    @Test
    fun loopGuardBlocksConsecutiveScreenshotOnSameScreen() {
        val guard = LoopGuard()
        guard.observeScreen("pkg|ui1|img1")
        assertFalse(guard.shouldBlockConsecutiveCapture("capture_shot"))
        guard.recordExecutedAction("capture_shot")

        // Same screen -> consecutive capture_shot and save_screenshot must be blocked
        guard.observeScreen("pkg|ui1|img1")
        assertTrue(guard.shouldBlockConsecutiveCapture("capture_shot"))
        assertTrue(guard.shouldBlockConsecutiveCapture("save_screenshot"))
        assertFalse(guard.shouldBlockConsecutiveCapture("share_last_shot"))

        // Executing share_last_shot resets consecutive capture block
        guard.recordExecutedAction("share_last_shot")
        assertFalse(guard.shouldBlockConsecutiveCapture("capture_shot"))

        // Screen change also allows capture again
        guard.recordExecutedAction("capture_shot")
        assertTrue(guard.shouldBlockConsecutiveCapture("capture_shot"))
        guard.observeScreen("pkg|ui2|img2")
        assertFalse(guard.shouldBlockConsecutiveCapture("capture_shot"))
    }

    @Test
    fun localShortcutGuardBlocksLongAndMultiStepCommands() {
        assertTrue(LocalShortcutGuard.canUseOpenAppShortcut("WhatsApp aç", TurkishText.foldTrWords("WhatsApp aç")))
        assertTrue(LocalShortcutGuard.canUseOpenAppShortcut("Instagram'ı aç", TurkishText.foldTrWords("Instagram'ı aç")))
        assertTrue(LocalShortcutGuard.canUseOpenAppShortcut("YouTube Music aç", TurkishText.foldTrWords("YouTube Music aç")))
        assertTrue(LocalShortcutGuard.isShortSingleCommand("ekran görüntüsü al", TurkishText.foldTrWords("ekran görüntüsü al")))

        val blockedMulti = listOf(
            "Instagram'a girip ekran görüntüsü çekip KisiAlfa'ya gönder",
            "WhatsApp aç sonra KisiAlfa'ya mesaj at",
            "WhatsApp aç ve ara",
            "YouTube aç ardından video bul",
            "Ayarlar aç, wifi kapat",
            "ekran görüntüsü al ve KisiAlfa'ya at",
            "Galeri aç fotoğrafı paylaş"
        )
        for (cmd in blockedMulti) {
            val folded = TurkishText.foldTrWords(cmd)
            assertFalse("Expected blocked shortcut for '$cmd'", LocalShortcutGuard.canUseOpenAppShortcut(cmd, folded))
        }
        assertFalse(
            LocalShortcutGuard.isShortSingleCommand(
                "ekran görüntüsü al ve KisiAlfa'ya at",
                TurkishText.foldTrWords("ekran görüntüsü al ve KisiAlfa'ya at")
            )
        )
    }

    @Test
    fun retryExecutorRetries429TimeoutAndJsonParse() {
        // HTTP 429: 2 retries then success
        var calls429 = 0
        var sleeps429 = 0L
        val statuses429 = mutableListOf<String>()
        val res429 = AgentRetryExecutor.execute(
            maxTransientRetries = 2,
            maxJsonRetries = 1,
            retryDelayMs = 2000L,
            sleepFn = { sleeps429 += it },
            onRetryStatus = { statuses429.add(it) },
            callModel = {
                calls429++
                if (calls429 <= 2) throw HttpRetryableException(429, "rate limit")
                """{"action":"done","params":{"speak":"Tamam"}}"""
            }
        )
        assertEquals("done", res429.action)
        assertEquals(3, calls429)
        assertEquals(4000L, sleeps429)
        assertEquals(2, statuses429.size)

        // SocketTimeoutException: 2 retries then friendly exception
        var callsTimeout = 0
        try {
            AgentRetryExecutor.execute(
                maxTransientRetries = 2,
                maxJsonRetries = 1,
                retryDelayMs = 2000L,
                sleepFn = {},
                callModel = {
                    callsTimeout++
                    throw SocketTimeoutException("timeout")
                }
            )
            fail("Expected AgentFriendlyException after timeout retries")
        } catch (e: AgentFriendlyException) {
            assertEquals(3, callsTimeout)
            assertTrue(e.message!!.contains("zaman aşımı", ignoreCase = true))
        }

        // JSONException: 1 retry with strict JSON hint then success
        var jsonCalls = 0
        var sawHint = false
        val resJson = AgentRetryExecutor.execute(
            maxTransientRetries = 2,
            maxJsonRetries = 1,
            retryDelayMs = 2000L,
            sleepFn = {},
            callModel = { hint ->
                jsonCalls++
                if (hint != null) sawHint = true
                if (jsonCalls == 1) "bozuk yanıt" else """{"action":"back","params":{}}"""
            }
        )
        assertEquals("back", resJson.action)
        assertEquals(2, jsonCalls)
        assertTrue(sawHint)

        // Abort cancels immediately during retry wait
        var abortFlag = false
        var callsAbort = 0
        try {
            AgentRetryExecutor.execute(
                maxTransientRetries = 2,
                maxJsonRetries = 1,
                retryDelayMs = 2000L,
                sleepFn = { abortFlag = true },
                shouldAbort = { abortFlag },
                callModel = {
                    callsAbort++
                    throw HttpRetryableException(429, "busy")
                }
            )
            fail("Expected AgentAbortedException")
        } catch (_: AgentAbortedException) {
            assertEquals(1, callsAbort)
        }
    }

    @Test
    fun agentErrorFormatterProducesCleanTurkishMessages() {
        assertTrue(AgentErrorFormatter.toTurkishMessage(SocketTimeoutException("read timed out")).contains("zaman aşımı", ignoreCase = true))
        assertTrue(AgentErrorFormatter.toTurkishMessage(UnknownHostException("no host")).contains("İnternet", ignoreCase = true))
        assertTrue(AgentErrorFormatter.toTurkishMessage(JSONException("bad json")).contains("yanıt", ignoreCase = true))
        assertTrue(AgentErrorFormatter.toTurkishMessage(SecurityException("denied")).contains("izin", ignoreCase = true))
        assertTrue(AgentErrorFormatter.toTurkishMessage(QuotaExceededException("Kota doldu")).contains("Kota"))
        val generic = AgentErrorFormatter.toTurkishMessage(NullPointerException("internal detail"))
        assertFalse(generic.contains("NullPointerException"))
        assertFalse(generic.contains("internal detail"))
    }

    @Test
    fun agentStateTracksSavedScreenshotPath() {
        AgentState.clearScreenshot()
        assertFalse(AgentState.hasSavedScreenshot())

        val tmp = File.createTempFile("skydive_test_", ".jpg")
        try {
            tmp.writeBytes(byteArrayOf(1, 2, 3, 4))
            AgentState.recordScreenshot(tmp.absolutePath, "com.instagram.android", 12345L)
            assertTrue(AgentState.hasSavedScreenshot())
            assertEquals("com.instagram.android", AgentState.lastScreenshotPackage)
            assertEquals(12345L, AgentState.lastScreenshotAtMs)
        } finally {
            tmp.delete()
            AgentState.clearScreenshot()
        }
        assertFalse(AgentState.hasSavedScreenshot())
    }

    @Test
    fun sensitiveActionGuardCatchesMediaSendButtons() {
        assertTrue(SensitiveActionGuard.getSensitiveReason("", "com.whatsapp:id/send_media_button", "com.whatsapp", false) != null)
        assertTrue(SensitiveActionGuard.getSensitiveReason("", "com.whatsapp:id/fab_send", "com.whatsapp", false) != null)
        assertTrue(SensitiveActionGuard.getSensitiveReason("Resmi gönder", "", "com.whatsapp", false) != null)
        assertTrue(SensitiveActionGuard.getSensitiveReason("Fotoğrafı gönder", "", "com.whatsapp", false) != null)
    }

    @Test
    fun agentActionParserSupportsClearFirst() {
        val snake = AgentActionParser.parseStrict(
            """{"action":"tap_and_type","params":{"id":5,"text":"Merhaba","clear_first":true,"submit":true}}"""
        )
        assertEquals("tap_and_type", snake.action)
        assertTrue(snake.clearFirst)
        assertTrue(snake.submit)

        val camel = AgentActionParser.parseStrict(
            """{"action":"type_text","params":{"text":"Test","clearFirst":true}}"""
        )
        assertEquals("type_text", camel.action)
        assertTrue(camel.clearFirst)
        assertFalse(camel.submit)

        val defaultOff = AgentActionParser.parseStrict(
            """{"action":"type_text","params":{"text":"Test"}}"""
        )
        assertFalse(defaultOff.clearFirst)
    }

    @Test
    fun textInputHelperPrioritizesSearchUrlAndCoordinateInputs() {
        // Priority viewIds & AutoCompleteTextView recognition
        assertTrue(TextInputHelper.isPriorityInputViewId("com.whatsapp:id/search_src_text"))
        assertTrue(TextInputHelper.isPriorityInputViewId("com.android.chrome:id/url_bar"))
        assertTrue(TextInputHelper.isPriorityInputViewId("com.google.android.googlequicksearchbox:id/search_box_text"))
        assertTrue(TextInputHelper.isPriorityInputViewId("com.instagram.android:id/search_input"))
        assertTrue(TextInputHelper.isPriorityInputViewId("com.whatsapp:id/entry"))
        assertTrue(TextInputHelper.isPriorityInputViewId("app:id/custom_input"))
        assertTrue(TextInputHelper.isEditableOrTextInput(false, "android.widget.AutoCompleteTextView"))
        assertTrue(TextInputHelper.isEditableOrTextInput(false, "android.widget.EditText"))
        assertFalse(TextInputHelper.isEditableOrTextInput(false, "android.widget.TextView"))

        // Stage (b): priority search_src_text beats generic EditText
        val nativeCandidates = listOf(
            EditableCandidateInfo(0, "com.app:id/other_box", "android.widget.EditText", true, false, true, true, 10, 400, 900, 500),
            EditableCandidateInfo(1, "com.whatsapp:id/search_src_text", "android.widget.AutoCompleteTextView", true, false, true, true, 10, 100, 900, 180)
        )
        assertEquals(1, TextInputHelper.selectBestEditableIndex(nativeCandidates, targetX = null, targetY = null))

        // Stage (b): tapping directly on an HTML webpage input beats untouched Chrome url_bar
        val browserCandidates = listOf(
            EditableCandidateInfo(0, "com.android.chrome:id/url_bar", "android.widget.EditText", true, false, true, true, 50, 80, 950, 160),
            EditableCandidateInfo(1, "html_email_field", "android.widget.EditText", true, false, true, true, 80, 680, 920, 760)
        )
        assertEquals(1, TextInputHelper.selectBestEditableIndex(browserCandidates, targetX = 500, targetY = 720))

        // Stage (b): focused editable node wins when tapping without non-bar coordinate hit
        val focusedCandidates = listOf(
            EditableCandidateInfo(0, "com.android.chrome:id/url_bar", "android.widget.EditText", true, true, true, true, 50, 80, 950, 160),
            EditableCandidateInfo(1, "html_search", "android.widget.EditText", true, false, true, true, 80, 680, 920, 760)
        )
        assertEquals(0, TextInputHelper.selectBestEditableIndex(focusedCandidates, targetX = 500, targetY = 120))

        // Stage (c): coordinate fallback when isVisibleToUser is false in custom WebView
        val hiddenVisCandidates = listOf(
            EditableCandidateInfo(0, "a", "android.widget.EditText", true, false, false, true, 0, 100, 1000, 200),
            EditableCandidateInfo(1, "b", "android.widget.EditText", true, false, false, true, 0, 500, 1000, 620)
        )
        assertEquals(1, TextInputHelper.selectBestEditableIndex(hiddenVisCandidates, targetX = 300, targetY = 550))
        assertEquals(-1, TextInputHelper.selectBestEditableIndex(hiddenVisCandidates, targetX = 300, targetY = 900))
    }

    @Test
    fun textInputHelperVerifiesTextAndDetectsHintOrBrowser() {
        assertTrue(TextInputHelper.didTextWriteSucceed("hava durumu", "hava durumu", false, "Ara"))
        assertTrue(TextInputHelper.didTextWriteSucceed("google.com", "https://google.com", false, "URL ara"))
        assertFalse(TextInputHelper.didTextWriteSucceed("hava durumu", "hava durumu", true, "hava durumu"))
        assertFalse(
            TextInputHelper.didTextWriteSucceed(
                "KisiAlfa",
                "Meta AI'a sor veya ara",
                false,
                "Meta AI'a sor veya ara"
            )
        )
        assertFalse(TextInputHelper.didTextWriteSucceed("Merhaba", "", false, "Mesaj yaz"))
        assertTrue(TextInputHelper.didTextWriteSucceed("", "", false, null))
        assertTrue(TextInputHelper.didTextWriteSucceed("", "Ara", true, "Ara"))

        assertTrue(TextInputHelper.isWebOrBrowserContext("com.android.chrome", "android.widget.EditText", false))
        assertTrue(TextInputHelper.isWebOrBrowserContext("com.sec.android.app.sbrowser", "android.widget.EditText", false))
        assertTrue(TextInputHelper.isWebOrBrowserContext("org.mozilla.firefox", "android.widget.EditText", false))
        assertTrue(TextInputHelper.isWebOrBrowserContext("com.example.app", "android.webkit.WebView", false))
        assertTrue(TextInputHelper.isWebOrBrowserContext("com.example.app", "android.widget.EditText", true))
        assertFalse(TextInputHelper.isWebOrBrowserContext("com.whatsapp", "android.widget.EditText", false))
        assertFalse(TextInputHelper.isWebOrBrowserContext("com.android.settings", "android.widget.EditText", false))
    }

    @Test
    fun actionSpeedProfileCyclingAndScaling() {
        assertEquals(ActionSpeedProfile.SLOW, ActionSpeedProfile.fromKey("slow"))
        assertEquals(ActionSpeedProfile.NORMAL, ActionSpeedProfile.fromKey("normal"))
        assertEquals(ActionSpeedProfile.TURBO, ActionSpeedProfile.fromKey("TURBO"))
        assertEquals(ActionSpeedProfile.NORMAL, ActionSpeedProfile.fromKey("unknown"))

        assertEquals(ActionSpeedProfile.NORMAL, ActionSpeedProfile.SLOW.next())
        assertEquals(ActionSpeedProfile.TURBO, ActionSpeedProfile.NORMAL.next())
        assertEquals(ActionSpeedProfile.SLOW, ActionSpeedProfile.TURBO.next())

        assertTrue(ActionSpeedProfile.TURBO.tapDurationMs < ActionSpeedProfile.NORMAL.tapDurationMs)
        assertTrue(ActionSpeedProfile.NORMAL.tapDurationMs < ActionSpeedProfile.SLOW.tapDurationMs)

        assertTrue(ActionSpeedProfile.TURBO.scaleMinSettle(700L) < ActionSpeedProfile.NORMAL.scaleMinSettle(700L))
        assertTrue(ActionSpeedProfile.NORMAL.scaleMinSettle(700L) < ActionSpeedProfile.SLOW.scaleMinSettle(700L))
        assertTrue(ActionSpeedProfile.TURBO.scaleMaxWait(1200L) < ActionSpeedProfile.NORMAL.scaleMaxWait(1200L))
        assertTrue(ActionSpeedProfile.NORMAL.scaleMaxWait(1200L) < ActionSpeedProfile.SLOW.scaleMaxWait(1200L))
    }

    @Test
    fun annotationColorResolverHandlesHexAndTurkishColorNames() {
        assertEquals("#FACC15", AnnotationColorResolver.resolveHex("sarı", "#FFFFFF"))
        assertEquals("#EF4444", AnnotationColorResolver.resolveHex("kırmızı", "#FFFFFF"))
        assertEquals("#EB090D16", AnnotationColorResolver.resolveHex("siyah", "#EB0F172A", defaultAlphaHex = "EB"))
        assertEquals("#00FF88", AnnotationColorResolver.resolveHex("#0f8", "#FFFFFF"))
        assertEquals("#ABCDEF", AnnotationColorResolver.resolveHex("gecersiz-renk", "#ABCDEF"))

        assertEquals("arrow", AnnotationColorResolver.normalizeShape("ok"))
        assertEquals("callout", AnnotationColorResolver.normalizeShape("balon"))
        assertEquals("highlight", AnnotationColorResolver.normalizeShape("vurgu"))
        assertEquals("circle", AnnotationColorResolver.normalizeShape("halka"))
        assertEquals("circle", AnnotationColorResolver.normalizeShape("unknown"))
    }

    @Test
    fun agentActionParserParsesAnnotateScreenAndClearAnnotations() {
        val single = AgentActionParser.parseStrict(
            """{"plan":["Göster"],"thought":"Hedef bulundu","step_label":"İşaretleniyor","action":"annotate_screen","params":{"shape":"ok","x":400,"y":600,"x2":500,"y2":500,"label":"Buraya dokun","color":"sarı","text_color":"siyah","bg_color":"beyaz","clear_previous":true,"duration_ms":12000}}"""
        )
        assertEquals("annotate_screen", single.action)
        assertEquals(1, single.annotations.size)
        assertEquals("arrow", single.annotations[0].shape)
        assertEquals(400, single.annotations[0].x)
        assertEquals(600, single.annotations[0].y)
        assertEquals(500, single.annotations[0].x2)
        assertEquals(500, single.annotations[0].y2)
        assertEquals("Buraya dokun", single.annotations[0].label)
        assertEquals("#FACC15", single.annotations[0].strokeColorHex)
        assertEquals("#090D16", single.annotations[0].textColorHex)
        assertEquals("#EBFFFFFF", single.annotations[0].bgColorHex)
        assertTrue(single.annotations[0].clearPrevious)
        assertEquals(12000L, single.annotations[0].autoDismissMs)

        val multi = AgentActionParser.parseStrict(
            """{"action":"annotate_screen","params":{"clear_previous":true,"annotations":[{"shape":"circle","id":4,"label":"İlk"},{"shape":"callout","x":300,"y":700,"label":"İkinci"}]}}"""
        )
        assertEquals("annotate_screen", multi.action)
        assertEquals(2, multi.annotations.size)
        assertTrue(multi.annotations[0].clearPrevious)
        assertFalse(multi.annotations[1].clearPrevious)
        assertEquals(4, multi.annotations[0].targetId)
        assertEquals("callout", multi.annotations[1].shape)

        assertEquals("clear_annotations", AgentActionParser.parseStrict("""{"action":"clear_overlay"}""").action)
        assertEquals("clear_annotations", AgentActionParser.parseStrict("""{"action":"clear_annotations"}""").action)
    }

    @Test
    fun localShortcutGuardRoutesTutorialQueriesToPlanner() {
        val okCmd = "WhatsApp aç"
        assertTrue(LocalShortcutGuard.canUseOpenAppShortcut(okCmd, TurkishText.foldTrWords(okCmd)))

        val tutorial1 = "WhatsApp nasıl açılır göster"
        assertFalse(LocalShortcutGuard.canUseOpenAppShortcut(tutorial1, TurkishText.foldTrWords(tutorial1)))
        assertFalse(LocalShortcutGuard.isShortSingleCommand(tutorial1, TurkishText.foldTrWords(tutorial1)))

        val tutorial2 = "Ayarlar nerede bana göster"
        assertFalse(LocalShortcutGuard.canUseOpenAppShortcut(tutorial2, TurkishText.foldTrWords(tutorial2)))

        val tutorial3 = "Wi-Fi nereden kapatılır öğret"
        assertFalse(LocalShortcutGuard.canUseOpenAppShortcut(tutorial3, TurkishText.foldTrWords(tutorial3)))
    }

    @Test
    fun loopGuardResetsStreakOnMidTaskSteering() {
        val guard = LoopGuard()
        assertEquals(0, guard.observeScreen("sigSame"))
        guard.recordAction("tap_id:9")
        assertEquals(1, guard.observeScreen("sigSame"))
        guard.recordAction("tap_id:9")
        assertEquals(2, guard.observeScreen("sigSame"))
        assertTrue(guard.buildStuckWarning("tap_id(9)") != null)
        assertTrue(guard.shouldBlockRepeatedAction("tap_id:9"))

        guard.resetOnUserSteering()
        assertEquals(0, guard.unchangedCount)
        assertEquals(null, guard.buildStuckWarning("tap_id(9)"))
        assertFalse(guard.shouldBlockRepeatedAction("tap_id:9"))
    }

    @Test
    fun retryExecutorHandles503WithProgressiveBackoffAndNoFallbackAction() {
        // 503 failing across all 3 retries (4 total calls) -> sleeps 2s, 4s, 6s (total 12s) and throws exact message
        var calls = 0
        val sleepBuckets = mutableListOf<Long>()
        var currentSleep = 0L
        val statuses = mutableListOf<String>()
        try {
            AgentRetryExecutor.execute(
                maxTransientRetries = 3,
                maxJsonRetries = 1,
                retryDelaysMs = AgentRetryExecutor.DEFAULT_TRANSIENT_RETRY_DELAYS_MS,
                sleepFn = { currentSleep += it },
                onRetryStatus = { msg ->
                    if (currentSleep > 0L) {
                        sleepBuckets.add(currentSleep)
                        currentSleep = 0L
                    }
                    statuses.add(msg)
                },
                callModel = {
                    if (currentSleep > 0L) {
                        sleepBuckets.add(currentSleep)
                        currentSleep = 0L
                    }
                    calls++
                    throw HttpRetryableException(503, "HTTP 503")
                }
            )
            fail("Expected AgentFriendlyException after 3 HTTP 503 retries")
        } catch (e: AgentFriendlyException) {
            assertEquals(4, calls)
            assertEquals(listOf(2000L, 4000L, 6000L), sleepBuckets)
            assertEquals(
                listOf(
                    "Sunucu yoğun (503), tekrar deneniyor (1/3)...",
                    "Sunucu yoğun (503), tekrar deneniyor (2/3)...",
                    "Sunucu yoğun (503), tekrar deneniyor (3/3)..."
                ),
                statuses
            )
            assertEquals(
                "Gemini sunucusu geçici olarak yoğun (503), birazdan tekrar dene",
                e.message
            )
        }

        // HTTP 500/502/504 and transient IOException also retry without executing empty/fallback actions
        for (transientCode in listOf(500, 502, 504)) {
            var attempts = 0
            val res = AgentRetryExecutor.execute(
                sleepFn = {},
                callModel = {
                    attempts++
                    if (attempts == 1) throw HttpRetryableException(transientCode, "HTTP $transientCode")
                    """{"action":"tap_id","params":{"id":3}}"""
                }
            )
            assertEquals("tap_id", res.action)
            assertEquals(2, attempts)
        }

        var ioAttempts = 0
        val ioRes = AgentRetryExecutor.execute(
            sleepFn = {},
            callModel = {
                ioAttempts++
                if (ioAttempts <= 2) throw java.io.IOException("connection reset")
                """{"action":"done","params":{"speak":"Hazır"}}"""
            }
        )
        assertEquals("done", ioRes.action)
        assertEquals(3, ioAttempts)
    }

    @Test
    fun appNavigationGuardFormatsAppHeaderAndDetectsLauncherAndSearch() {
        assertEquals(
            "Şu anki uygulama: WhatsApp (com.whatsapp)",
            AppNavigationGuard.formatActiveAppHeader("WhatsApp", "com.whatsapp")
        )
        assertEquals("WhatsApp", AppNavigationGuard.knownAppNameForPackage("com.whatsapp"))
        assertEquals("Instagram", AppNavigationGuard.knownAppNameForPackage("com.instagram.android"))
        assertEquals("Ana Ekran", AppNavigationGuard.knownAppNameForPackage("com.sec.android.app.launcher"))

        assertTrue(AppNavigationGuard.isLauncherPackage("com.sec.android.app.launcher"))
        assertTrue(AppNavigationGuard.isLauncherPackage("com.google.android.apps.nexuslauncher"))
        assertTrue(AppNavigationGuard.isLauncherPackage("com.miui.home"))
        assertTrue(AppNavigationGuard.isLauncherPackage("com.custom.home", defaultLauncherPkg = "com.custom.home"))
        assertFalse(AppNavigationGuard.isLauncherPackage("com.whatsapp"))

        val searchNodes = listOf(
            SomNode(1, 0, 0, 100, 100, 50, 50, 50, 50, "Ara", "menuitem_search", true, false, false, false, false)
        )
        val plainNodes = listOf(
            SomNode(1, 0, 0, 100, 100, 50, 50, 50, 50, "Gönder", "send", true, false, false, false, false)
        )
        assertTrue(AppNavigationGuard.hasInAppSearchNode(searchNodes))
        assertFalse(AppNavigationGuard.hasInAppSearchNode(plainNodes))
    }

    @Test
    fun appNavigationGuardBlocksSameScreenBackAndRedundantOpenApp() {
        val guard = AppNavigationGuard()
        guard.observeScreen("com.whatsapp", "ui1", "com.sec.android.app.launcher")

        assertTrue(AppNavigationGuard.isSameScreenGoal("bu ekrandaki mesajı sil"))
        assertTrue(AppNavigationGuard.isSameScreenGoal("buna bas"))
        assertFalse(AppNavigationGuard.isSameScreenGoal("bu ekrandaki fotoğrafı kaydet sonra Instagram aç"))

        // Same-screen goal blocks both back and open_app
        val backSameScreen = guard.evaluateBack("bu ekrandaki mesajı sil", "com.whatsapp", "WhatsApp", hasInAppSearch = false)
        assertFalse(backSameScreen.allowed)
        assertTrue(backSameScreen.warningForPrompt!!.contains("ASLA back veya open_app"))

        val openSameScreen = guard.evaluateOpenApp("bu ekrandaki mesajı sil", "instagram", "com.instagram.android", "com.whatsapp", "WhatsApp")
        assertFalse(openSameScreen.allowed)

        // Already inside com.whatsapp -> open_app("whatsapp") blocked immediately
        val redundantOpen = guard.evaluateOpenApp("WhatsApp'ta KisiAlfa'ya mesaj at", "whatsapp", "com.whatsapp", "com.whatsapp", "WhatsApp")
        assertFalse(redundantOpen.allowed)
        assertTrue(redundantOpen.warningForPrompt!!.contains("Zaten WhatsApp"))
    }

    @Test
    fun appNavigationGuardPreventsExitReenterLoopToLauncher() {
        val launcher = "com.sec.android.app.launcher"

        // Scenario A: Inside WhatsApp chat -> 1st back allowed -> Chats screen has search icon -> 2nd back blocked before launcher exit
        val guardA = AppNavigationGuard()
        guardA.observeScreen("com.whatsapp", "chat_screen", launcher)
        assertTrue(guardA.evaluateBack("WhatsApp'ta KisiAlfa sohbetini aç", "com.whatsapp", "WhatsApp", hasInAppSearch = false, defaultLauncherPkg = launcher).allowed)
        guardA.recordActionExecuted("back", "com.whatsapp")

        guardA.observeScreen("com.whatsapp", "chats_list", launcher)
        val secondBack = guardA.evaluateBack("WhatsApp'ta KisiAlfa sohbetini aç", "com.whatsapp", "WhatsApp", hasInAppSearch = true, defaultLauncherPkg = launcher)
        assertFalse(secondBack.allowed)
        assertTrue(secondBack.warningForPrompt!!.contains("tap_and_type"))

        // Scenario B: Back accidentally exits to launcher -> allow 1 recovery open_app with warning, then block repeat back and 3rd open_app
        val guardB = AppNavigationGuard()
        guardB.observeScreen(launcher, "home_1", launcher)
        assertTrue(guardB.evaluateOpenApp("WhatsApp'ta KisiAlfa bul", "whatsapp", "com.whatsapp", launcher, "Ana Ekran", launcher).allowed)
        guardB.recordActionExecuted("open_app", launcher, "com.whatsapp", "whatsapp")

        guardB.observeScreen("com.whatsapp", "chats_root", launcher)
        assertTrue(guardB.evaluateBack("WhatsApp'ta KisiAlfa bul", "com.whatsapp", "WhatsApp", hasInAppSearch = false, defaultLauncherPkg = launcher).allowed)
        guardB.recordActionExecuted("back", "com.whatsapp")

        // Dropped to launcher after back!
        guardB.observeScreen(launcher, "home_1", launcher)
        // Back on launcher is blocked
        assertFalse(guardB.evaluateBack("WhatsApp'ta KisiAlfa bul", launcher, "Ana Ekran", hasInAppSearch = false, defaultLauncherPkg = launcher).allowed)
        // Recovery open_app allowed once with warning
        val recovery = guardB.evaluateOpenApp("WhatsApp'ta KisiAlfa bul", "whatsapp", "com.whatsapp", launcher, "Ana Ekran", launcher)
        assertTrue(recovery.allowed)
        assertTrue(recovery.warningForPrompt != null)
        guardB.recordActionExecuted("open_app", launcher, "com.whatsapp", "whatsapp")

        // Back inside WhatsApp: immediate back is now blocked to stop çık-gir loop!
        guardB.observeScreen("com.whatsapp", "chats_root", launcher)
        val repeatBack = guardB.evaluateBack("WhatsApp'ta KisiAlfa bul", "com.whatsapp", "WhatsApp", hasInAppSearch = false, defaultLauncherPkg = launcher)
        assertFalse(repeatBack.allowed)

        // And a 3rd open_app for com.whatsapp from launcher is blocked
        guardB.observeScreen(launcher, "home_1", launcher)
        val thirdOpen = guardB.evaluateOpenApp("WhatsApp'ta KisiAlfa bul", "whatsapp", "com.whatsapp", launcher, "Ana Ekran", launcher)
        assertFalse(thirdOpen.allowed)

        // Explicit back goal is always allowed, and mid-task steering resets guard
        assertTrue(guardB.evaluateBack("geri git", "com.whatsapp", "WhatsApp", hasInAppSearch = true, defaultLauncherPkg = launcher).allowed)
        guardB.resetOnUserSteering()
        assertTrue(guardB.evaluateOpenApp("WhatsApp'ı aç", "whatsapp", "com.whatsapp", launcher, "Ana Ekran", launcher).allowed)
    }

    @Test
    fun modelChainExecutorFailsOverOn503And429With600msAndPinsWorkingModel() {
        val expectedChain = listOf(
            "gemini-3.5-flash-lite",
            "gemini-3.8-flash",
            "gemini-helium",
            "gemini-3.6-flash",
            "gemini-3.1-flash-lite"
        )
        assertEquals(expectedChain, ModelChainExecutor.MODEL_CHAIN)
        assertEquals(expectedChain, ModelChainExecutor.buildChain("gemini-3.5-flash-lite"))
        assertEquals(expectedChain, ModelChainExecutor.buildChain("gemini-2.0-flash"))
        assertEquals(expectedChain, GeminiAgentClient.MODEL_CHAIN)

        val session = ModelChainSession(expectedChain)
        val calledStep1 = mutableListOf<String>()
        val switches = mutableListOf<Pair<String, Int?>>()
        var sleepBucket = 0L
        val sleepBuckets = mutableListOf<Long>()

        val act1 = ModelChainExecutor.execute(
            session = session,
            switchDelayMs = 600L,
            sleepFn = { sleepBucket += it },
            onModelSwitch = { nextModel, code -> switches.add(nextModel to code) },
            callModel = { model, _ ->
                if (sleepBucket > 0L) {
                    sleepBuckets.add(sleepBucket)
                    sleepBucket = 0L
                }
                calledStep1.add(model)
                when (model) {
                    "gemini-3.5-flash-lite" -> throw HttpRetryableException(503, "Overloaded")
                    "gemini-3.8-flash" -> throw HttpRetryableException(429, "Quota exceeded")
                    "gemini-helium" -> """{"action":"tap_id","params":{"id":4},"expected_screen":"Sohbet","progress":"yaklasiyor"}"""
                    else -> throw AssertionError("Unexpected model called: $model")
                }
            }
        )
        assertEquals("tap_id", act1.action)
        assertEquals("Sohbet", act1.expectedScreen)
        assertEquals("yaklasiyor", act1.progress)
        assertEquals(listOf("gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-helium"), calledStep1)
        assertEquals(listOf(600L, 600L), sleepBuckets)
        assertEquals(listOf("gemini-3.8-flash" to 503, "gemini-helium" to 429), switches)
        assertEquals("gemini-helium", session.currentModel)
        assertTrue(session.isUsingFallback)

        // Step 2 must stick directly to gemini-helium
        val calledStep2 = mutableListOf<String>()
        val act2 = ModelChainExecutor.execute(
            session = session,
            sleepFn = {},
            callModel = { model, _ ->
                calledStep2.add(model)
                """{"action":"done","params":{"speak":"OK"}}"""
            }
        )
        assertEquals("done", act2.action)
        assertEquals(listOf("gemini-helium"), calledStep2)
    }

    @Test
    fun modelChainExecutorThrowsFullHttpCodeAndShortMessageWhenAllModelsFail() {
        val session503 = ModelChainSession()
        var calls503 = 0
        val sleepBuckets503 = mutableListOf<Long>()
        var currentSleep = 0L
        try {
            ModelChainExecutor.execute(
                session = session503,
                sleepFn = { currentSleep += it },
                callModel = { _, _ ->
                    if (currentSleep > 0L) {
                        sleepBuckets503.add(currentSleep)
                        currentSleep = 0L
                    }
                    calls503++
                    throw HttpRetryableException(503, "Overloaded")
                }
            )
            fail("Expected AgentFriendlyException")
        } catch (e: AgentFriendlyException) {
            assertEquals(5, calls503)
            assertEquals(listOf(600L, 600L, 600L, 600L), sleepBuckets503)
            assertTrue(e.message!!.contains("503"))
            assertTrue(e.message!!.contains("Overloaded"))
        }

        val session429 = ModelChainSession()
        try {
            ModelChainExecutor.execute(
                session = session429,
                sleepFn = {},
                callModel = { _, _ -> throw HttpRetryableException(429, "Too many requests") }
            )
            fail("Expected QuotaExceededException")
        } catch (e: QuotaExceededException) {
            assertTrue(e.message!!.contains("429"))
            assertTrue(e.message!!.contains("Too many requests"))
        }

        // HTTP 401 should fail fast on the first model without cycling the chain
        val session401 = ModelChainSession()
        var calls401 = 0
        try {
            ModelChainExecutor.execute(
                session = session401,
                sleepFn = {},
                callModel = { _, _ ->
                    calls401++
                    throw AgentFriendlyException("API anahtarı geçersiz veya yetkisiz (HTTP 401)")
                }
            )
            fail("Expected AgentFriendlyException")
        } catch (e: AgentFriendlyException) {
            assertEquals(1, calls401)
            assertTrue(e.message!!.contains("401"))
        }
    }

    @Test
    fun agentActionParserParsesExpectedScreenAndProgress() {
        val a1 = AgentActionParser.parseStrict(
            """{"action":"tap_id","params":{"id":2},"expected_screen":"Arama sonuçları","progress":"yaklaşıyor"}"""
        )
        assertEquals("Arama sonuçları", a1.expectedScreen)
        assertEquals("yaklasiyor", a1.progress)

        assertEquals("ayni", AgentActionParser.parseStrict("""{"action":"wait","progress":"stalled"}""").progress)
        assertEquals("yaklasiyor", AgentActionParser.parseStrict("""{"action":"wait","goal_progress":"closer"}""").progress)
        assertEquals("uzaklasti", AgentActionParser.parseStrict("""{"action":"wait","progress":"geriledi"}""").progress)
        assertEquals("tamamlandi", AgentActionParser.parseStrict("""{"action":"done","progress":"completed"}""").progress)
    }

    @Test
    fun screenObstacleDetectorDetectsCaptchaAuthSecureAndPopupsWithoutFalsePositives() {
        // Secure blank screen
        val secure = ScreenObstacleDetector.detectHumanHandoffObstacle("com.bank.app", emptyList(), emptyList(), isSecureBlack = true)
        assertEquals(ObstacleType.SECURE_SCREEN, secure?.type)

        // CAPTCHA
        val captchaNodes = listOf(
            SomNode(1, 0, 0, 100, 100, 50, 50, 50, 50, "Ben robot değilim", "recaptcha_checkbox", true, false, false, true, false)
        )
        val captcha = ScreenObstacleDetector.detectHumanHandoffObstacle("com.android.chrome", captchaNodes, emptyList(), false)
        assertEquals(ObstacleType.CAPTCHA, captcha?.type)

        // Password EditText
        val pwNodes = listOf(
            SomNode(1, 0, 0, 100, 100, 50, 50, 50, 50, "Şifre", "password_input", true, true, false, false, false)
        )
        val auth = ScreenObstacleDetector.detectHumanHandoffObstacle("com.example.app", pwNodes, emptyList(), false)
        assertEquals(ObstacleType.AUTH_OR_SECRET, auth?.type)

        // Normal Settings row mentioning "Şifreler" (clickable, NOT editable) must NOT false-trigger
        val settingsNodes = listOf(
            SomNode(1, 0, 0, 100, 100, 50, 50, 50, 50, "Şifreler ve hesaplar", "title", true, false, false, false, false)
        )
        assertEquals(null, ScreenObstacleDetector.detectHumanHandoffObstacle("com.android.settings", settingsNodes, emptyList(), false))

        // Recoverable permission dialog
        val permHint = ScreenObstacleDetector.detectRecoverableInterrupt(
            "com.google.android.permissioncontroller", emptyList(), listOf("Kamera izni"), false, "tap_id", 0
        )
        assertEquals("permission", permHint?.kind)

        // Recoverable ad/popup with close button
        val popupNodes = listOf(
            SomNode(7, 800, 100, 900, 180, 850, 140, 850, 140, "✕", "close_btn", true, false, false, false, false)
        )
        val popupHint = ScreenObstacleDetector.detectRecoverableInterrupt(
            "com.example.app", popupNodes, listOf("Sponsored reklam"), false, "tap_id", 0
        )
        assertEquals("popup", popupHint?.kind)
        assertEquals(7, popupHint?.dismissNodeId)
    }

    @Test
    fun recoveryPlannerBlocksRepeatedActionOnUnchangedScreenAndEscalates() {
        val planner = RecoveryPlanner()
        planner.observeNewScreen("S1", screenChanged = true, previousProgress = "")
        val decFirst = planner.evaluateBeforeExecution("S1", "tap_id", "tap_id:5", unchangedCount = 0, hasInAppSearch = true)
        assertTrue(decFirst.allowExecution)
        planner.recordExecuted("S1", "tap_id", "tap_id:5", "Ara ikonu", "Arama kutusu")

        // Unchanged screen after tap_id -> 2nd attempt must be blocked with Layer 1 tap_xy/alternative hint
        planner.observeNewScreen("S1", screenChanged = false, previousProgress = "ayni")
        val decSecond = planner.evaluateBeforeExecution("S1", "tap_id", "tap_id:5", unchangedCount = 1, hasInAppSearch = true)
        assertFalse(decSecond.allowExecution)
        assertFalse(decSecond.escalateToHandoff)
        assertTrue(decSecond.warningForPrompt!!.contains("tap_xy"))

        // Context includes expected_screen comparison
        val ctx = planner.buildPromptRecoveryContext(unchangedCount = 1, hasInAppSearch = true, interruptHint = null)
        assertTrue(ctx!!.contains("Arama kutusu"))

        // Keyboard auto-hide triggers once on unchanged screen after non-typing action
        assertTrue(planner.shouldAutoHideKeyboard(imeVisible = true, unchangedCount = 1))
        planner.recordAutoKeyboardHidden()
        assertFalse(planner.shouldAutoHideKeyboard(imeVisible = true, unchangedCount = 1))

        // Typing action never triggers auto-hide
        planner.observeNewScreen("S2", screenChanged = true, previousProgress = "yaklasiyor")
        planner.recordExecuted("S2", "tap_and_type", "tap_and_type:1", "Yaz", "Sonuçlar")
        planner.observeNewScreen("S2", screenChanged = false, previousProgress = "ayni")
        assertFalse(planner.shouldAutoHideKeyboard(imeVisible = true, unchangedCount = 1))

        // Second block on the same screen escalates to handoff
        planner.observeNewScreen("S1", screenChanged = false, previousProgress = "ayni")
        assertTrue(planner.buildPromptRecoveryContext(unchangedCount = 2, hasInAppSearch = true, interruptHint = null)!!.contains("tap_and_type"))
        planner.evaluateBeforeExecution("S1", "tap_id", "tap_id:5", unchangedCount = 1, hasInAppSearch = true)
        val decEscalate = planner.evaluateBeforeExecution("S1", "tap_id", "tap_id:5", unchangedCount = 2, hasInAppSearch = true)
        assertFalse(decEscalate.allowExecution)
        assertTrue(decEscalate.escalateToHandoff)
        assertTrue(decEscalate.warningForPrompt!!.contains("ask_user"))
    }

    @Test
    fun recoveryPlannerDetectsPingPongOscillationAndResetsOnHandoff() {
        val planner = RecoveryPlanner()
        planner.observeNewScreen("S1", screenChanged = true, previousProgress = "")
        planner.observeNewScreen("S2", screenChanged = true, previousProgress = "yaklasiyor")
        planner.observeNewScreen("S1", screenChanged = true, previousProgress = "uzaklasti")
        assertFalse(planner.hasPingPongOscillation())
        planner.observeNewScreen("S2", screenChanged = true, previousProgress = "uzaklasti")
        assertTrue(planner.hasPingPongOscillation())

        val ctx = planner.buildPromptRecoveryContext(unchangedCount = 0, hasInAppSearch = true, interruptHint = null)
        assertTrue(ctx!!.contains("Salınım Döngüsü"))

        planner.resetOnUserSteeringOrHandoff()
        assertFalse(planner.hasPingPongOscillation())
        assertEquals("", planner.lastExpectedScreen)
        assertEquals(0, planner.noProgressStreak)
        assertEquals(0, planner.blockedOnCurrentScreen)
    }
}






