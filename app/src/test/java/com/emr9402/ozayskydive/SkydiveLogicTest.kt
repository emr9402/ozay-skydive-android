package com.emr9402.ozayskydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
}


