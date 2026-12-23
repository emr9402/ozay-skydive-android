package com.emr9402.ozayskydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkydiveLogicTest {

    private val sampleContacts = listOf(
        ContactMatcher.RawContact("Eymeniga", "0532 111 12 34"),
        ContactMatcher.RawContact("Ahmet Yılmaz", "+90 533 222 33 44"),
        ContactMatcher.RawContact("Ahmet Kaya", "0534 555 66 77"),
        ContactMatcher.RawContact("Mehmet Demir", "0535 888 99 00"),
        ContactMatcher.RawContact("Ayşe Öztürk", "0536 123 45 67"),
        ContactMatcher.RawContact("Aysu Çelik", "0537 234 56 78"),
        ContactMatcher.RawContact("Ali", "0538 345 67 89"),
        ContactMatcher.RawContact("Alper Aydın", "0539 456 78 90"),
        ContactMatcher.RawContact("Şule Çağlar", "0542 000 11 22"),
        ContactMatcher.RawContact("İsmail Şahin", "0543 333 44 55"),
        ContactMatcher.RawContact("İsmail Şahin", "+905433334455"),
        ContactMatcher.RawContact("Can", "0544 111 22 33"),
        ContactMatcher.RawContact("Can", "0544 999 88 77")
    )

    @Test
    fun exactAndTurkishFoldedMatch() {
        val res1 = ContactMatcher.matchContacts("eymeniga", sampleContacts)
        assertTrue(res1 is ContactMatcher.ContactMatchResult.ExactSingle)
        assertEquals("Eymeniga", (res1 as ContactMatcher.ContactMatchResult.ExactSingle).candidate.displayName)
        assertEquals("905321111234", res1.candidate.normalizedPhone)

        val res2 = ContactMatcher.matchContacts("sule caglar", sampleContacts)
        assertTrue(res2 is ContactMatcher.ContactMatchResult.ExactSingle)
        assertEquals("Şule Çağlar", (res2 as ContactMatcher.ContactMatchResult.ExactSingle).candidate.displayName)

        val res3 = ContactMatcher.matchContacts("ahmet yilmaz", sampleContacts)
        assertTrue(res3 is ContactMatcher.ContactMatchResult.ExactSingle)
        assertEquals("Ahmet Yılmaz", (res3 as ContactMatcher.ContactMatchResult.ExactSingle).candidate.displayName)
    }

    @Test
    fun rejectsShortReverseContainsAndMidWordContains() {
        assertEquals(ContactMatcher.ContactMatchResult.NotFound, ContactMatcher.matchContacts("A", sampleContacts))
        assertEquals(ContactMatcher.ContactMatchResult.NotFound, ContactMatcher.matchContacts("men", sampleContacts))
        assertEquals(ContactMatcher.ContactMatchResult.NotFound, ContactMatcher.matchContacts("miga", sampleContacts))
        assertEquals(ContactMatcher.ContactMatchResult.NotFound, ContactMatcher.matchContacts("z", sampleContacts))
    }

    @Test
    fun rejectsLowSimilarityAndShortFuzzyQueries() {
        // "Ahmet" vs "Mehmet" similarity is 4/6 = 0.66 < 0.80 (Ahmet matches Tier 1, so test against Mehmet-only list)
        val ahmetVsMehmet = ContactMatcher.matchContacts(
            "Mehmet",
            listOf(ContactMatcher.RawContact("Ahmet", "05321112233"))
        )
        assertEquals(ContactMatcher.ContactMatchResult.NotFound, ahmetVsMehmet)

        // "Ayse" vs "Aysu" similarity is 3/4 = 0.75 < 0.80
        val ayseVsAysu = ContactMatcher.matchContacts(
            "Ayşe",
            listOf(ContactMatcher.RawContact("Aysu", "05321112233"))
        )
        assertEquals(ContactMatcher.ContactMatchResult.NotFound, ayseVsAysu)

        // < 4 char query must NOT fuzzy match "Alper"
        val shortNonFuzzy = ContactMatcher.matchContacts(
            "Alx",
            listOf(ContactMatcher.RawContact("Alper", "05321112233"))
        )
        assertEquals(ContactMatcher.ContactMatchResult.NotFound, shortNonFuzzy)

        // "Ali" exact-matches "Ali" only, NOT "Alper"
        val aliExact = ContactMatcher.matchContacts("Ali", sampleContacts)
        assertTrue(aliExact is ContactMatcher.ContactMatchResult.ExactSingle)
        assertEquals("Ali", (aliExact as ContactMatcher.ContactMatchResult.ExactSingle).candidate.displayName)
    }

    @Test
    fun acceptsHighSimilarityTypoForFourPlusChars() {
        val res = ContactMatcher.matchContacts("Eymenigaa", sampleContacts)
        assertTrue(res is ContactMatcher.ContactMatchResult.ExactSingle)
        assertEquals("Eymeniga", (res as ContactMatcher.ContactMatchResult.ExactSingle).candidate.displayName)
    }

    @Test
    fun ambiguousCandidatesDeduplicationAndDistinctNumbers() {
        val multiAhmet = ContactMatcher.matchContacts("Ahmet", sampleContacts)
        assertTrue(multiAhmet is ContactMatcher.ContactMatchResult.Ambiguous)
        assertEquals(2, (multiAhmet as ContactMatcher.ContactMatchResult.Ambiguous).candidates.size)

        // Duplicate same number collapsed into single entry
        val dedupIsmail = ContactMatcher.matchContacts("ismail sahin", sampleContacts)
        assertTrue(dedupIsmail is ContactMatcher.ContactMatchResult.ExactSingle)
        assertEquals("İsmail Şahin", (dedupIsmail as ContactMatcher.ContactMatchResult.ExactSingle).candidate.displayName)

        // Distinct phone numbers for same name remain Ambiguous so user can pick
        val multiCan = ContactMatcher.matchContacts("Can", sampleContacts)
        assertTrue(multiCan is ContactMatcher.ContactMatchResult.Ambiguous)
        assertEquals(2, (multiCan as ContactMatcher.ContactMatchResult.Ambiguous).candidates.size)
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
        assertTrue(ContactMatcher.matchesUiLabelSafely("Eymeniga", "Eymeniga"))
        assertTrue(ContactMatcher.matchesUiLabelSafely("aile grubu", "Aile Grubu (12 kişi)"))
        assertTrue(ContactMatcher.matchesUiLabelSafely("Eymenigaa", "Eymeniga"))
        assertTrue(ContactMatcher.matchesUiLabelSafely("eymen", "Eymeniga"))
        assertFalse(ContactMatcher.matchesUiLabelSafely("men", "Eymeniga"))
        assertFalse(ContactMatcher.matchesUiLabelSafely("a", "Ahmet Yılmaz"))
        assertFalse(ContactMatcher.matchesUiLabelSafely("Ahmet", "Mehmet"))
    }

    @Test
    fun selfCorrectionAndTurkishIndexStability() {
        assertEquals("Instagram aç", TurkishText.resolveSelfCorrection("WhatsApp aç... ahh pardon Instagram aç"))
        assertEquals("YouTube aç", TurkishText.resolveSelfCorrection("Instagram aç yok YouTube aç"))
        assertEquals("Spotify aç", TurkishText.resolveSelfCorrection("TikTok aç hayır Spotify aç"))
        assertEquals("geri git", TurkishText.resolveSelfCorrection("ana ekrana dön dur geri git"))
        assertEquals("Ayarları aç", TurkishText.resolveSelfCorrection("Kamera aç vazgeçtim Ayarları aç"))
        assertEquals("Elraenn ara", TurkishText.resolveSelfCorrection("Müzik değil Elraenn ara"))
        // Dotted uppercase İ index stability test
        assertEquals("İsmail'i ara", TurkishText.resolveSelfCorrection("İİİ Ahmet değil İsmail'i ara"))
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
}
