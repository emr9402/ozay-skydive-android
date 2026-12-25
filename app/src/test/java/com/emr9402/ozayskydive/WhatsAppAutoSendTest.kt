package com.emr9402.ozayskydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WhatsAppAutoSendTest {

    @Test
    fun buildsDirectSendUrlWithPureDigitsAndEncodedSpaces() {
        val url = WhatsAppAutoSendHelper.buildDirectSendUrl("+90 555 123 45 67", "Eve geliyorum ğüşiöç!")
        assertTrue(url.startsWith("https://api.whatsapp.com/send?phone=905551234567&text="))
        assertTrue(url.contains("Eve%20geliyorum"))
        assertFalse(url.contains("+"))

        assertEquals(
            "https://api.whatsapp.com/send?phone=905551234567",
            WhatsAppAutoSendHelper.buildDirectSendUrl("+90 (555) 123-45-67", "   ")
        )
    }

    @Test
    fun choosesPreferredInstalledWhatsAppPackageWithoutBrowserFallback() {
        assertEquals(
            "com.whatsapp",
            WhatsAppAutoSendHelper.choosePreferredWhatsAppPackage(setOf("com.whatsapp", "com.whatsapp.w4b"))
        )
        assertEquals(
            "com.whatsapp.w4b",
            WhatsAppAutoSendHelper.choosePreferredWhatsAppPackage(setOf("com.whatsapp.w4b"))
        )
        assertNull(
            WhatsAppAutoSendHelper.choosePreferredWhatsAppPackage(setOf("com.android.chrome"))
        )
    }

    @Test
    fun selectsExactSendIdOverFallbackAndRejectsVoiceMicOrMisplacedButtons() {
        val entry = WhatsAppAutoSendHelper.EntryBounds(left = 40, top = 2100, right = 880, bottom = 2240)
        val screenW = 1080
        val screenH = 2400

        // Voice mic button must be rejected even if placed on the bottom-right next to entry
        val voiceMic = WhatsAppAutoSendHelper.SendButtonCandidate(
            viewId = "com.whatsapp:id/voice_note_btn",
            contentDescription = "Gönder sesli mesaj",
            className = "android.widget.ImageButton",
            left = 900, top = 2100, right = 1040, bottom = 2240,
            visible = true, enabled = true, editable = false
        )
        // Upper-half button labeled "Gönder" must be rejected
        val topSend = WhatsAppAutoSendHelper.SendButtonCandidate(
            viewId = "com.whatsapp:id/other_top_btn",
            contentDescription = "Gönder",
            className = "android.widget.ImageButton",
            left = 900, top = 300, right = 1040, bottom = 440,
            visible = true, enabled = true, editable = false
        )
        // Left-side button labeled "Gönder" must be rejected
        val leftSend = WhatsAppAutoSendHelper.SendButtonCandidate(
            viewId = "com.whatsapp:id/left_btn",
            contentDescription = "Gönder",
            className = "android.widget.ImageButton",
            left = 10, top = 2100, right = 150, bottom = 2240,
            visible = true, enabled = true, editable = false
        )
        // Valid fallback Send button on bottom-right beside entry
        val fallbackSend = WhatsAppAutoSendHelper.SendButtonCandidate(
            viewId = "",
            contentDescription = "Gönder",
            className = "android.widget.ImageButton",
            left = 900, top = 2100, right = 1040, bottom = 2240,
            visible = true, enabled = true, editable = false
        )
        // Exact priority (a) Send button ID
        val exactSend = WhatsAppAutoSendHelper.SendButtonCandidate(
            viewId = "com.whatsapp:id/send",
            contentDescription = "",
            className = "android.widget.ImageButton",
            left = 900, top = 2100, right = 1040, bottom = 2240,
            visible = true, enabled = true, editable = false
        )

        assertEquals(
            -1,
            WhatsAppAutoSendHelper.selectBestSendButtonIndex(
                listOf(voiceMic, topSend, leftSend),
                entry, screenW, screenH
            )
        )
        assertEquals(
            3,
            WhatsAppAutoSendHelper.selectBestSendButtonIndex(
                listOf(voiceMic, topSend, leftSend, fallbackSend),
                entry, screenW, screenH
            )
        )
        assertEquals(
            4,
            WhatsAppAutoSendHelper.selectBestSendButtonIndex(
                listOf(voiceMic, topSend, leftSend, fallbackSend, exactSend),
                entry, screenW, screenH
            )
        )
        // WhatsApp Business exact ID also accepted
        val w4bSend = exactSend.copy(viewId = "com.whatsapp.w4b:id/send")
        assertEquals(
            0,
            WhatsAppAutoSendHelper.selectBestSendButtonIndex(listOf(w4bSend), entry, screenW, screenH)
        )
    }

    @Test
    fun entryEmptyDetectionIgnoresPlaceholderHints() {
        assertFalse(WhatsAppAutoSendHelper.isEntryTextNonEmpty("", "Mesaj", false))
        assertFalse(WhatsAppAutoSendHelper.isEntryTextNonEmpty("   ", "Mesaj", false))
        assertFalse(WhatsAppAutoSendHelper.isEntryTextNonEmpty("Mesaj", "Mesaj", true))
        assertFalse(WhatsAppAutoSendHelper.isEntryTextNonEmpty("Mesaj", "Mesaj", false))
        assertFalse(WhatsAppAutoSendHelper.isEntryTextNonEmpty("Message", "message", false))
        assertTrue(WhatsAppAutoSendHelper.isEntryTextNonEmpty("Eve geliyorum", "Mesaj", false))
    }

    @Test
    fun decideAfterActionClickPreventsDoubleSendAndTriggersSingleGestureFallbackWhenNeeded() {
        // ACTION_CLICK succeeded and entry cleared -> DONE_SENT (no second click!)
        assertEquals(
            WhatsAppAutoSendHelper.SendFollowUp.DONE_SENT,
            WhatsAppAutoSendHelper.decideAfterActionClick(
                actionClickSucceeded = true,
                entryFound = true,
                entryStillHasText = false,
                sendButtonStillVisible = true
            )
        )
        // ACTION_CLICK succeeded and Send button disappeared (back to voice mic) -> DONE_SENT
        assertEquals(
            WhatsAppAutoSendHelper.SendFollowUp.DONE_SENT,
            WhatsAppAutoSendHelper.decideAfterActionClick(
                actionClickSucceeded = true,
                entryFound = true,
                entryStillHasText = true,
                sendButtonStillVisible = false
            )
        )
        // ACTION_CLICK succeeded but entry node missing -> DONE_SENT conservatively (no double-send!)
        assertEquals(
            WhatsAppAutoSendHelper.SendFollowUp.DONE_SENT,
            WhatsAppAutoSendHelper.decideAfterActionClick(
                actionClickSucceeded = true,
                entryFound = false,
                entryStillHasText = false,
                sendButtonStillVisible = true
            )
        )
        // ACTION_CLICK succeeded yet 300ms later entry still has text & Send still visible -> single gesture fallback
        assertEquals(
            WhatsAppAutoSendHelper.SendFollowUp.FALLBACK_GESTURE_TAP,
            WhatsAppAutoSendHelper.decideAfterActionClick(
                actionClickSucceeded = true,
                entryFound = true,
                entryStillHasText = true,
                sendButtonStillVisible = true
            )
        )
        // ACTION_CLICK returned false while Send button is visible & entry still has text -> gesture fallback
        assertEquals(
            WhatsAppAutoSendHelper.SendFollowUp.FALLBACK_GESTURE_TAP,
            WhatsAppAutoSendHelper.decideAfterActionClick(
                actionClickSucceeded = false,
                entryFound = true,
                entryStillHasText = true,
                sendButtonStillVisible = true
            )
        )
        // ACTION_CLICK returned false and entry already empty -> DONE_SENT
        assertEquals(
            WhatsAppAutoSendHelper.SendFollowUp.DONE_SENT,
            WhatsAppAutoSendHelper.decideAfterActionClick(
                actionClickSucceeded = false,
                entryFound = true,
                entryStillHasText = false,
                sendButtonStillVisible = true
            )
        )
        // ACTION_CLICK returned false and button disappeared -> DONE_UNCONFIRMED (do not tap blindly)
        assertEquals(
            WhatsAppAutoSendHelper.SendFollowUp.DONE_UNCONFIRMED,
            WhatsAppAutoSendHelper.decideAfterActionClick(
                actionClickSucceeded = false,
                entryFound = true,
                entryStillHasText = true,
                sendButtonStillVisible = false
            )
        )
    }

    @Test
    fun serviceSourceUsesDirectPackageAndNoBrowserFallbackForWhatsAppSend() {
        val root = generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/AndroidManifest.xml").exists() }
            ?: throw AssertionError("Repository root not found")

        val svc = File(root, "app/src/main/java/com/emr9402/ozayskydive/OzayAccessibilityService.kt").readText()
        val waStart = svc.indexOf("private fun executeWhatsAppSend(")
        assertTrue(waStart >= 0)
        val waBody = svc.substring(waStart, svc.indexOf("private fun tryStartPackageUri("))
        assertTrue(waBody.contains("requestUserConfirmation("))
        assertTrue(waBody.contains("findInstalledWhatsAppPackage()"))
        assertTrue(waBody.contains("tryStartPackageUri(waPkg, uri)"))
        assertFalse("executeWhatsAppSend must never fall back to browser generic URI", waBody.contains("tryStartGenericUri"))
        assertTrue(waBody.contains("Mesaj gönderildi"))
        assertEquals(6000L, WhatsAppAutoSendHelper.SEND_WAIT_TIMEOUT_MS)
        assertEquals(250L, WhatsAppAutoSendHelper.SEND_POLL_INTERVAL_MS)
        assertEquals(150L, WhatsAppAutoSendHelper.SEND_SETTLE_DELAY_MS)
        assertEquals(300L, WhatsAppAutoSendHelper.SEND_VERIFY_DELAY_MS)
    }
}
