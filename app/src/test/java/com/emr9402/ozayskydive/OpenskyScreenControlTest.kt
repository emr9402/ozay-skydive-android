package com.emr9402.ozayskydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OpenskyScreenControlTest {

    private fun repoRoot(): File =
        generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/AndroidManifest.xml").exists() }
            ?: throw AssertionError("Repository root not found")

    @Test
    fun parsesInstantNavigationAndSystemCommands() {
        assertEquals(LocalCommand.ScrollDown, LocalCommandParser.parse("aşağı kaydır"))
        assertEquals(LocalCommand.ScrollDown, LocalCommandParser.parse("biraz aşağı kaydır"))
        assertEquals(LocalCommand.ScrollUp, LocalCommandParser.parse("yukarı kaydır"))
        assertEquals(LocalCommand.ScrollUp, LocalCommandParser.parse("yukarı çık"))
        assertEquals(LocalCommand.GoBack, LocalCommandParser.parse("geri"))
        assertEquals(LocalCommand.GoBack, LocalCommandParser.parse("geri git"))
        assertEquals(LocalCommand.GoHome, LocalCommandParser.parse("ana ekran"))
        assertEquals(LocalCommand.GoHome, LocalCommandParser.parse("ana ekrana dön"))
        assertEquals(LocalCommand.OpenRecents, LocalCommandParser.parse("son uygulamalar"))
        assertEquals(LocalCommand.OpenNotifications, LocalCommandParser.parse("bildirimleri aç"))
        assertEquals(LocalCommand.OpenNotifications, LocalCommandParser.parse("bildirimleri göster"))

        assertEquals(LocalCommand.VolumeUp, LocalCommandParser.parse("sesi aç"))
        assertEquals(LocalCommand.VolumeUp, LocalCommandParser.parse("sesi yükselt"))
        assertEquals(LocalCommand.VolumeDown, LocalCommandParser.parse("sesi kıs"))
        assertEquals(LocalCommand.VolumeMute, LocalCommandParser.parse("sessize al"))
        assertEquals(LocalCommand.StopCancel, LocalCommandParser.parse("durdur"))
        assertEquals(LocalCommand.StopCancel, LocalCommandParser.parse("dur"))
        assertEquals(LocalCommand.StopCancel, LocalCommandParser.parse("iptal"))
        assertEquals(LocalCommand.StopCancel, LocalCommandParser.parse("iptal et"))
        assertEquals(LocalCommand.Flashlight(true), LocalCommandParser.parse("feneri aç"))
        assertEquals(LocalCommand.Flashlight(false), LocalCommandParser.parse("feneri kapat"))
        assertEquals(LocalCommand.TakeScreenshot, LocalCommandParser.parse("ekran görüntüsü çek"))
    }

    @Test
    fun parsesOpenAppCommandsAndRejectsMultiStepOrCriticalOnes() {
        val cases = listOf(
            "WhatsApp aç" to "WhatsApp",
            "YouTube aç" to "YouTube",
            "Instagram aç" to "Instagram",
            "Ayarlar aç" to "Ayarlar",
            "Chrome aç" to "Chrome",
            "Kamera aç" to "Kamera",
            "Hesap Makinesi aç" to "Hesap Makinesi"
        )
        for ((input, expectedApp) in cases) {
            assertEquals("Failed for '$input'", LocalCommand.OpenApp(expectedApp), LocalCommandParser.parse(input))
        }

        // Speech typo normalization
        assertEquals(LocalCommand.OpenApp("WhatsApp"), LocalCommandParser.parse("vatsap aç"))
        assertEquals(LocalCommand.OpenApp("YouTube"), LocalCommandParser.parse("yutup aç"))

        // Multi-step, critical, and Ozay personal queries must still route to Gemini
        val mustDelegateToAi = listOf(
            "WhatsApp aç ve anneme mesaj yaz",
            "Anneme eve geliyorum yaz",
            "Annemi ara",
            "Babama SMS gönder",
            "Sabah playlistimi aç",
            "Ders programımı göster",
            "Ödevlerimi göster",
            "Notlarımı göster",
            "Ayarlar aç, sonra Bluetooth kapat"
        )
        for (input in mustDelegateToAi) {
            assertNull("Expected AI delegation for '$input'", LocalCommandParser.parse(input))
        }
    }

    @Test
    fun parsesNumberOverlayCommandsAndTurkishIndices() {
        assertEquals(LocalCommand.ShowNumbers, LocalCommandParser.parse("numaraları göster"))
        assertEquals(LocalCommand.ShowNumbers, LocalCommandParser.parse("butonları numarala"))
        assertEquals(LocalCommand.ShowNumbers, LocalCommandParser.parse("ekranı numaralandır"))

        assertEquals(LocalCommand.HideNumbers, LocalCommandParser.parse("numaraları gizle"))
        assertEquals(LocalCommand.HideNumbers, LocalCommandParser.parse("numaraları kapat"))
        assertNull(LocalCommandParser.parse("kapat", hasActiveNumberOverlay = false))
        assertEquals(LocalCommand.HideNumbers, LocalCommandParser.parse("kapat", hasActiveNumberOverlay = true))
        assertEquals(LocalCommand.HideNumbers, LocalCommandParser.parse("gizle", hasActiveNumberOverlay = true))

        assertEquals(LocalCommand.TapNumber(3), LocalCommandParser.parse("3'e bas"))
        assertEquals(LocalCommand.TapNumber(5), LocalCommandParser.parse("5 tıkla"))
        assertEquals(LocalCommand.TapNumber(12), LocalCommandParser.parse("12'ye dokun"))
        assertEquals(LocalCommand.TapNumber(3), LocalCommandParser.parse("üçe bas"))
        assertEquals(LocalCommand.TapNumber(5), LocalCommandParser.parse("beş tıkla"))
        assertEquals(LocalCommand.TapNumber(12), LocalCommandParser.parse("on ikiye bas"))
        assertEquals(LocalCommand.TapNumber(4), LocalCommandParser.parse("numara 4 bas"))
        assertEquals(LocalCommand.TapNumber(4), LocalCommandParser.parse("4 numaraya tıkla"))

        // Bare number only triggers tap when numbered overlay is active
        assertNull(LocalCommandParser.parse("4", hasActiveNumberOverlay = false))
        assertEquals(LocalCommand.TapNumber(4), LocalCommandParser.parse("4", hasActiveNumberOverlay = true))
        assertEquals(LocalCommand.TapNumber(5), LocalCommandParser.parse("beş", hasActiveNumberOverlay = true))
    }

    @Test
    fun parsesHighlightCommandsSafely() {
        val search = LocalCommandParser.parse("arama butonunu göster")
        assertTrue(search is LocalCommand.HighlightTarget)
        assertEquals("arama", OpenskyScreenUtils.cleanHighlightQuery((search as LocalCommand.HighlightTarget).query))

        val settings = LocalCommandParser.parse("ayarları işaretle")
        assertTrue(settings is LocalCommand.HighlightTarget)
        assertEquals("ayarlar", OpenskyScreenUtils.cleanHighlightQuery((settings as LocalCommand.HighlightTarget).query))

        val sendBtn = LocalCommandParser.parse("gönder butonunu göster")
        assertTrue(sendBtn is LocalCommand.HighlightTarget)
        assertEquals("gonder", OpenskyScreenUtils.cleanHighlightQuery((sendBtn as LocalCommand.HighlightTarget).query))
    }

    @Test
    fun filterAndNumberDeduplicatesSortsAndSkipsHugeAndTinyElements() {
        val w = 1080
        val h = 2400
        val candidates = listOf(
            // Giant root container (should be skipped)
            RawScreenElement(UiBounds(0, 0, w, h), text = "Root", clickable = true),
            // Tiny icon (<16px)
            RawScreenElement(UiBounds(10, 10, 20, 20), text = "Dot", clickable = true),
            // Offscreen
            RawScreenElement(UiBounds(100, 2500, 300, 2600), text = "Off", clickable = true),
            // Non-clickable
            RawScreenElement(UiBounds(100, 100, 300, 200), text = "Static", clickable = false),
            // Bottom-right button (should be #3)
            RawScreenElement(UiBounds(700, 600, 960, 720), contentDescription = "Ayarlar", clickable = true),
            // Top-right button (should be #2) + duplicate overlapping wrapper
            RawScreenElement(UiBounds(800, 120, 940, 240), text = "", viewId = "app:id/search_btn", clickable = true),
            RawScreenElement(UiBounds(802, 122, 938, 238), contentDescription = "Ara", viewId = "app:id/search_btn", clickable = true),
            // Top-left button (should be #1)
            RawScreenElement(UiBounds(40, 126, 200, 236), text = "Menü", clickable = true)
        )

        val numbered = OpenskyScreenUtils.filterAndNumberClickableElements(candidates, w, h)
        assertEquals(3, numbered.size)
        assertEquals(1, numbered[0].number)
        assertEquals("Menü", numbered[0].label)
        assertEquals(2, numbered[1].number)
        assertEquals("Ara", numbered[1].label)
        assertEquals(3, numbered[2].number)
        assertEquals("Ayarlar", numbered[2].label)

        // Cap enforcement
        val many = (0 until 70).map { i ->
            RawScreenElement(
                bounds = UiBounds((i % 5) * 200 + 10, (i / 5) * 120 + 10, (i % 5) * 200 + 150, (i / 5) * 120 + 90),
                text = "Btn $i",
                clickable = true
            )
        }
        assertEquals(
            OpenskyScreenUtils.MAX_NUMBERED_ELEMENTS,
            OpenskyScreenUtils.filterAndNumberClickableElements(many, w, h).size
        )
    }

    @Test
    fun findBestHighlightMatchSupportsTurkishEnglishSynonymsAndResourceIds() {
        val w = 1080
        val h = 2400
        val elements = listOf(
            RawScreenElement(UiBounds(0, 0, w, h), contentDescription = "Arama ekranı", clickable = false),
            RawScreenElement(UiBounds(840, 120, 960, 240), contentDescription = "Search", viewId = "com.app:id/search_bar", clickable = true),
            RawScreenElement(UiBounds(40, 500, 420, 620), text = "Ayarlar", clickable = true),
            RawScreenElement(UiBounds(500, 500, 880, 620), text = "Profil", clickable = true)
        )

        val searchMatch = OpenskyScreenUtils.findBestHighlightMatch("arama butonunu", elements, w, h)
        assertNotNull(searchMatch)
        assertEquals("Search", searchMatch!!.label)

        val settingsMatch = OpenskyScreenUtils.findBestHighlightMatch("ayarları", elements, w, h)
        assertNotNull(settingsMatch)
        assertEquals("Ayarlar", settingsMatch!!.label)

        val settingsEn = OpenskyScreenUtils.findBestHighlightMatch("settings", elements, w, h)
        assertNotNull(settingsEn)
        assertEquals("Ayarlar", settingsEn!!.label)

        assertNull(OpenskyScreenUtils.findBestHighlightMatch("uçak modu", elements, w, h))
    }

    @Test
    fun serviceSourceInvariantsMatchOpenskyAndFrictionFreeConfirmationPolicy() {
        val root = repoRoot()
        val svc = File(root, "app/src/main/java/com/emr9402/ozayskydive/OzayAccessibilityService.kt").readText()
        val ctrl = File(root, "app/src/main/java/com/emr9402/ozayskydive/OpenskyScreenControl.kt").readText()

        // Local command runs BEFORE Gemini routeIntent inside runGoal()
        val runGoalBlock = svc.substringAfter("private fun runGoal(")
        val localIdx = runGoalBlock.indexOf("tryInstantLocalCommand(cleanGoal)")
        val routeIdx = runGoalBlock.indexOf("GeminiAgentClient.routeIntent(")
        assertTrue("tryInstantLocalCommand must run before GeminiAgentClient.routeIntent in runGoal()", localIdx in 1 until routeIdx)

        // Overlay window is non-touchable and non-focusable
        assertTrue(svc.contains("WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE"))
        assertTrue(svc.contains("WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE"))
        assertTrue(svc.contains("OpenskyOverlayView"))
        assertTrue(svc.contains("OpenskyScreenUtils.HIGHLIGHT_DURATION_MS"))
        assertEquals(3000L, OpenskyScreenUtils.HIGHLIGHT_DURATION_MS)

        // Preserved no-op stubs expected by SkydiveIntentRouterAndOzayTest
        assertTrue(svc.contains("private fun clearAnnotations() = Unit"))
        assertTrue(svc.contains("private fun removeAnnotationOverlay() = Unit"))
        assertFalse(svc.contains("annotationOverlayView"))

        // Instant local command handlers do NOT ask confirmation
        val localBlock = svc.substring(svc.indexOf("private fun tryInstantLocalCommand("), svc.indexOf("private fun getActiveAppRootNode("))
        assertFalse("Instant local commands must never request user confirmation", localBlock.contains("requestUserConfirmation("))

        // Critical actions KEEP mandatory confirmation
        assertTrue(svc.contains("requestUserConfirmation(prompt, \"Ara\")"))
        assertTrue(svc.contains("requestUserConfirmation(prompt, if (message.isNotBlank()) \"Gönder\" else \"Aç\")"))

        // Zero draw allocations hint: Paint/RectF declared as class properties outside onDraw
        val onDrawBody = ctrl.substringAfter("override fun onDraw(canvas: Canvas)")
        assertFalse("onDraw must not allocate Paint", onDrawBody.contains("Paint("))
        assertFalse("onDraw must not allocate RectF", onDrawBody.contains("RectF("))

        // Universal findSendButton wiring & zero-confirmation instant send invariants
        assertTrue(svc.contains("private fun findSendButton("))
        val waInspect = svc.substring(svc.indexOf("private fun inspectWhatsAppChat("), svc.indexOf("private fun performClickOnNodeOrAncestor("))
        assertTrue("inspectWhatsAppChat must reuse findSendButton", waInspect.contains("findSendButton("))
        val highlightBlock = svc.substring(svc.indexOf("private fun executeHighlightElement("), svc.indexOf("private fun tryInstantLocalCommand("))
        assertTrue("executeHighlightElement must use isSendQuery and findSendButton", highlightBlock.contains("OpenskyScreenUtils.isSendQuery(") && highlightBlock.contains("findSendButton("))
        assertTrue("tryInstantLocalCommand PressSend must use findSendButton and clickNodeOrGesture", localBlock.contains("LocalCommand.PressSend") && localBlock.contains("findSendButton(") && localBlock.contains("clickNodeOrGesture("))
    }

    @Test
    fun parsesDirectSendCommandsAndKeepsCompoundMessagesForAi() {
        val sendPhrases = listOf(
            "gönder",
            "GÖNDER",
            "gönder tuşuna bas",
            "gönder butonuna bas",
            "mesajı gönder",
            "yolla",
            "ilet",
            "send",
            "send message"
        )
        for (phrase in sendPhrases) {
            assertEquals("Expected PressSend for '$phrase'", LocalCommand.PressSend, LocalCommandParser.parse(phrase))
        }

        // Highlight send button must NOT press send
        val showSend = LocalCommandParser.parse("gönder tuşunu göster")
        assertTrue(showSend is LocalCommand.HighlightTarget)
        assertTrue(OpenskyScreenUtils.isSendQuery((showSend as LocalCommand.HighlightTarget).query))

        // Full message / multi-step sentences must still route to Gemini
        val aiOnly = listOf(
            "anneme mesaj gönder",
            "anneme mesaj yolla ve ara",
            "babama selam gönder",
            "WhatsApp aç ve mesajı gönder"
        )
        for (phrase in aiOnly) {
            assertNull("Expected Gemini routing for '$phrase'", LocalCommandParser.parse(phrase))
        }
    }

    @Test
    fun universalSendFinderMatchesAllKnownIdsAndRejectsNonSendButtons() {
        val w = 1080
        val h = 2400
        val ids = listOf(
            "com.whatsapp:id/send",
            "com.whatsapp.w4b:id/send",
            "org.telegram.messenger:id/send_button",
            "com.google.android.apps.messaging:id/send_message_button",
            "com.google.android.apps.messaging:id/send_message_button_icon",
            "com.app:id/send_button_container",
            "com.instagram.android:id/row_thread_composer_button_send",
            "com.app:id/chat_send_button",
            "com.app:id/btn_send",
            "com.app:id/send_btn"
        )
        for (id in ids) {
            val list = listOf(
                RawScreenElement(UiBounds(920, 2100, 1050, 2230), viewId = "com.app:id/voice_record_btn", contentDescription = "Sesli mesaj", clickable = true, className = "android.widget.ImageButton"),
                RawScreenElement(UiBounds(920, 2100, 1050, 2230), viewId = id, clickable = true, className = "android.widget.ImageButton")
            )
            assertEquals("Failed to match resource ID $id", 1, UniversalSendFinder.findBestSendElementIndex(list, w, h))
        }

        val rejectedIds = listOf(
            "com.whatsapp:id/voice_note_btn",
            "com.app:id/mic_send_button",
            "com.app:id/cancel_send",
            "com.app:id/resend_button",
            "com.app:id/sender_name",
            "com.app:id/sending_spinner"
        )
        for (id in rejectedIds) {
            assertFalse("Should reject non-send ID $id", UniversalSendFinder.isSendResourceId(id))
        }
    }

    @Test
    fun universalSendFinderHandlesTurkishTextPriorityAndPositionFallback() {
        val w = 1080
        val h = 2400

        // Priority 1 (resource ID) beats Priority 2 (text/desc)
        val idVsText = listOf(
            RawScreenElement(UiBounds(100, 200, 320, 300), text = "Gönder", clickable = true, className = "android.widget.Button"),
            RawScreenElement(UiBounds(930, 2120, 1050, 2240), viewId = "com.app:id/send_button", clickable = true, className = "android.widget.ImageButton")
        )
        assertEquals(1, UniversalSendFinder.findBestSendElementIndex(idVsText, w, h))

        // Priority 2: Turkish/English text & contentDescription (case/diacritic insensitive)
        for (label in listOf("GÖNDER", "Send", "Mesaj gönder", "Send message", "yolla", "İLET")) {
            val els = listOf(
                RawScreenElement(UiBounds(40, 2120, 160, 2240), contentDescription = "Ek ekle", clickable = true, className = "android.widget.ImageButton"),
                RawScreenElement(UiBounds(920, 2120, 1040, 2240), contentDescription = label, clickable = true, className = "android.widget.ImageButton")
            )
            assertEquals("Failed text/desc match for '$label'", 1, UniversalSendFinder.findBestSendElementIndex(els, w, h))
        }

        // Priority 2 rejects "tekrar gönder" and "sesli mesaj"
        val nonSendLabels = listOf(
            RawScreenElement(UiBounds(500, 1000, 800, 1100), text = "Tekrar gönder", clickable = true),
            RawScreenElement(UiBounds(920, 2120, 1040, 2240), contentDescription = "Sesli mesaj kaydet", clickable = true)
        )
        assertEquals(-1, UniversalSendFinder.findBestSendElementIndex(nonSendLabels, w, h))

        // Priority 3: Unlabeled ImageButton immediately right of focused EditText near right edge
        val unlabeledRow = listOf(
            RawScreenElement(UiBounds(20, 2080, 140, 2200), clickable = true, className = "android.widget.ImageButton"), // left attach icon
            RawScreenElement(UiBounds(900, 120, 1040, 240), clickable = true, className = "android.widget.ImageButton"), // top-right menu icon
            RawScreenElement(UiBounds(160, 2090, 900, 2190), editable = true, focused = true, className = "android.widget.EditText"), // composer box
            RawScreenElement(UiBounds(920, 2080, 1048, 2208), clickable = true, className = "android.widget.ImageButton") // unlabeled send icon
        )
        assertEquals(3, UniversalSendFinder.findBestSendElementIndex(unlabeledRow, w, h))

        // Priority 3 rejects unrelated long-text button next to composer
        val unrelatedTextRow = listOf(
            RawScreenElement(UiBounds(160, 2090, 860, 2190), editable = true, focused = true, className = "android.widget.EditText"),
            RawScreenElement(UiBounds(880, 2080, 1050, 2208), text = "Kapat", clickable = true, className = "android.widget.Button")
        )
        assertEquals(-1, UniversalSendFinder.findBestSendElementIndex(unrelatedTextRow, w, h))
    }

    @Test
    fun numberingIncludesIconImageButtonsWithContentDescOrSendIdEvenWithoutText() {
        val w = 1080
        val h = 2400
        val candidates = listOf(
            // Non-clickable ImageButton wrapped by clickable container -> ImageButton with desc/send ID should win
            RawScreenElement(UiBounds(920, 2100, 1048, 2228), clickable = true, className = "android.widget.FrameLayout"),
            RawScreenElement(UiBounds(924, 2104, 1044, 2224), viewId = "com.app:id/send_btn", clickable = false, className = "android.widget.ImageButton"),
            // Icon ImageView with contentDescription (clickable on parent)
            RawScreenElement(UiBounds(780, 2100, 890, 2210), contentDescription = "Emoji ekle", clickable = false, className = "android.widget.ImageView"),
            // Unlabeled ImageButton without viewId or contentDescription
            RawScreenElement(UiBounds(40, 2100, 150, 2210), clickable = true, className = "android.widget.ImageButton")
        )

        val numbered = OpenskyScreenUtils.filterAndNumberClickableElements(candidates, w, h)
        assertEquals(3, numbered.size)
        assertEquals("İkon", numbered[0].label)
        assertEquals("Emoji ekle", numbered[1].label)
        assertEquals("Gönder", numbered[2].label)
    }

    @Test
    fun accessibilityConfigAndSendFallbacksMatchWhatsAppRequirements() {
        val root = repoRoot()
        val xml = File(root, "app/src/main/res/xml/ozay_accessibility_config.xml").readText()
        assertTrue(
            "Missing required accessibilityFlags in ozay_accessibility_config.xml",
            xml.contains("flagDefault|flagReportViewIds|flagRetrieveInteractiveWindows|flagIncludeNotImportantViews")
        )

        assertTrue(UniversalSendFinder.SEND_RESOURCE_IDS.contains("send_container"))
        assertTrue(UniversalSendFinder.isSendResourceId("com.whatsapp:id/send_container"))
        assertTrue(UniversalSendFinder.isSendTextOrDesc("Gönder düğmesi"))
        assertTrue(UniversalSendFinder.isSendTextOrDesc("Tap to send"))
        assertFalse(UniversalSendFinder.isSendTextOrDesc("Tekrar gönder"))
        assertFalse(UniversalSendFinder.isSendTextOrDesc("Sesli mesaj gönder"))

        val pt = UniversalSendFinder.computeSendFallbackPoint(
            editBounds = UiBounds(120, 2100, 900, 2220),
            screenWidth = 1080,
            rightInsetPx = 84
        )
        assertEquals(996 to 2160, pt)

        val svc = File(root, "app/src/main/java/com/emr9402/ozayskydive/OzayAccessibilityService.kt").readText()
        assertTrue(svc.contains("findAccessibilityNodeInfosByViewId"))
        assertTrue(svc.contains("\"com.whatsapp:id/send\""))
        assertTrue(svc.contains("\"com.whatsapp.w4b:id/send\""))
        assertTrue(svc.contains("\"com.whatsapp:id/send_container\""))
        assertTrue(svc.contains("\"com.whatsapp:id/entry\""))
        assertTrue(svc.contains("dp(28)"))

        val waRootBlock = svc.substring(svc.indexOf("private fun getWhatsAppRootNode("), svc.indexOf("private data class WhatsAppChatState("))
        assertTrue("getWhatsAppRootNode must scan windows first", waRootBlock.indexOf("windows") in 1 until waRootBlock.indexOf("rootInActiveWindow"))
        val activeRootBlock = svc.substring(svc.indexOf("private fun getActiveAppRootNode("), svc.indexOf("private fun setOverlayVisibilitySync("))
        assertTrue("getActiveAppRootNode must scan windows first", activeRootBlock.indexOf("windows") in 1 until activeRootBlock.indexOf("rootInActiveWindow"))
    }
}
