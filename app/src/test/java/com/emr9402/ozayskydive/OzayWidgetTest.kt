package com.emr9402.ozayskydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OzayWidgetTest {

    private fun repoRoot(): File =
        generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/AndroidManifest.xml").exists() }
            ?: throw AssertionError("Repository root not found")

    private fun readRepoFile(relativePath: String): String {
        val file = File(repoRoot(), relativePath)
        assertTrue("Missing file: $relativePath", file.exists())
        return file.readText(Charsets.UTF_8)
    }

    @Test
    fun shouldShowSummaryRowRespectsHeightThresholds() {
        assertFalse(OzayWidgetLogic.shouldShowSummaryRow(48, 48))
        assertFalse(OzayWidgetLogic.shouldShowSummaryRow(70, 70))
        assertFalse(OzayWidgetLogic.shouldShowSummaryRow(95, 95))
        assertFalse(OzayWidgetLogic.shouldShowSummaryRow(0, 0))

        assertTrue(OzayWidgetLogic.shouldShowSummaryRow(96, 96))
        assertTrue(OzayWidgetLogic.shouldShowSummaryRow(48, 110))
        assertTrue(OzayWidgetLogic.shouldShowSummaryRow(96, 48))
        assertTrue(OzayWidgetLogic.shouldShowSummaryRow(120, 140))
    }

    @Test
    fun formatWidgetSummaryReturnsNullForEmptySnapshot() {
        assertNull(OzayWidgetLogic.formatWidgetSummary(OzaySnapshot()))
        assertNull(
            OzayWidgetLogic.formatWidgetSummary(
                OzaySnapshot(
                    homeworks = listOf("", "   ", "\n\t"),
                    todos = listOf("  ")
                )
            )
        )
    }

    @Test
    fun formatWidgetSummaryReturnsNullWhenOnlyCompletedItemsExist() {
        val snapshot = OzaySnapshot(
            homeworks = listOf(
                "[✓] Matematik sayfa 42",
                "✓ Fizik testi",
                "☑ Kimya laboratuvar raporu",
                "[x] Tarih özeti",
                "[X] Biyoloji soruları"
            ),
            todos = listOf(
                "[✓] Çantayı hazırla",
                "✓ Kitapları topla",
                "☑ Su matarasını doldur",
                "[x] Defteri kontrol et"
            )
        )
        assertNull(OzayWidgetLogic.formatWidgetSummary(snapshot))
    }

    @Test
    fun formatWidgetSummaryFormatsActiveHomeworksOnlySingleAndMultiple() {
        val single = OzayWidgetLogic.formatWidgetSummary(
            OzaySnapshot(
                homeworks = listOf("[✓] Biten ödev", "Matematik test 3")
            )
        )
        assertNotNull(single)
        assertTrue(single!!.contains("Ödev:"))
        assertFalse(single.contains("Ödev ("))
        assertTrue(single.contains("Matematik test 3"))
        assertFalse(single.contains("Görev"))
        assertFalse(single.contains("\n"))

        val multiple = OzayWidgetLogic.formatWidgetSummary(
            OzaySnapshot(
                homeworks = listOf(
                    "✓ Tamamlanan",
                    "Fizik 2. ünite soruları",
                    "Kimya ödevi",
                    "Edebiyat kitabı"
                )
            )
        )
        assertNotNull(multiple)
        assertTrue(multiple!!.contains("Ödev (3):"))
        assertTrue(multiple.contains("Fizik 2. ünite soruları"))
        assertFalse(multiple.contains("Görev"))
        assertFalse(multiple.contains("\n"))
    }

    @Test
    fun formatWidgetSummaryFormatsActiveTodosOnlySingleAndMultiple() {
        val single = OzayWidgetLogic.formatWidgetSummary(
            OzaySnapshot(
                todos = listOf("☑ Biten görev", "İngilizce kelime tekrarı")
            )
        )
        assertNotNull(single)
        assertTrue(single!!.contains("Görev:"))
        assertFalse(single.contains("Görev ("))
        assertTrue(single.contains("İngilizce kelime tekrarı"))
        assertFalse(single.contains("Ödev"))
        assertFalse(single.contains("\n"))

        val multiple = OzayWidgetLogic.formatWidgetSummary(
            OzaySnapshot(
                todos = listOf(
                    "[x] Eski görev",
                    "Deneme sınavına hazırlan",
                    "Notları düzenle"
                )
            )
        )
        assertNotNull(multiple)
        assertTrue(multiple!!.contains("Görev (2):"))
        assertTrue(multiple.contains("Deneme sınavına hazırlan"))
        assertFalse(multiple.contains("Ödev"))
        assertFalse(multiple.contains("\n"))
    }

    @Test
    fun formatWidgetSummaryCombinesActiveHomeworksAndTodosOnSingleBoundedLine() {
        val snapshot = OzaySnapshot(
            homeworks = listOf("Matematik\nfonksiyonlar", "Fizik optik"),
            todos = listOf("Çalışma\tmasasını topla", "Kitap oku", "Su iç")
        )
        val summary = OzayWidgetLogic.formatWidgetSummary(snapshot)
        assertNotNull(summary)
        assertTrue(summary!!.contains("Ödev (2):"))
        assertTrue(summary.contains("Matematik fonksiyonlar"))
        assertTrue(summary.contains("Görev (3):"))
        assertTrue(summary.contains("Çalışma masasını topla"))
        assertFalse(summary.contains("\n"))
        assertFalse(summary.contains("\r"))
        assertTrue(summary.length <= 110)
    }

    @Test
    fun formatWidgetSummaryTruncatesVeryLongTextCleanlyWithEllipsis() {
        val veryLongHomework = "Çok uzun bir ödev açıklaması " + "kelime ".repeat(30)
        val veryLongTodo = "Çok uzun bir yapılacak görev maddesi " + "detay ".repeat(25)
        val summary = OzayWidgetLogic.formatWidgetSummary(
            OzaySnapshot(
                homeworks = listOf(veryLongHomework),
                todos = listOf(veryLongTodo)
            )
        )
        assertNotNull(summary)
        assertTrue("Expected ellipsis at end, got: $summary", summary!!.endsWith("…"))
        assertTrue("Expected length <= 110, got ${summary.length}", summary.length <= 110)
        assertFalse(summary.contains("\n"))
        assertFalse(summary.contains("\r"))
    }

    @Test
    fun widgetIntentExtraConstantsMatchContract() {
        assertEquals("open_chat", OzayWidgetProvider.EXTRA_OPEN_CHAT)
        assertEquals("trigger_skydive_voice", OzayWidgetProvider.EXTRA_TRIGGER_SKYDIVE_VOICE)
        assertEquals("toggle_skydive_orb", OzayWidgetProvider.EXTRA_TOGGLE_SKYDIVE_ORB)
        assertTrue(OzayWidgetProvider.ACTION_TOGGLE_ORB.isNotBlank())
    }

    @Test
    fun widgetDrawablesLayoutAndMetadataResourcesExistAndMeetInvariants() {
        val requiredFiles = listOf(
            "app/src/main/res/drawable/widget_ozay_bg.xml",
            "app/src/main/res/drawable/ic_widget_mic.xml",
            "app/src/main/res/drawable/ic_widget_ozay_logo.xml",
            "app/src/main/res/drawable/ic_skydive_star.xml",
            "app/src/main/res/layout/widget_ozay.xml",
            "app/src/main/res/xml/ozay_widget_info.xml"
        )
        for (path in requiredFiles) {
            assertTrue("Expected resource file to exist: $path", File(repoRoot(), path).exists())
        }

        val infoXml = readRepoFile("app/src/main/res/xml/ozay_widget_info.xml")
        assertTrue(infoXml.contains("""android:minWidth="250dp""""))
        assertTrue(infoXml.contains("""android:minHeight="48dp""""))
        assertTrue(infoXml.contains("""android:resizeMode="horizontal|vertical""""))
        assertTrue(infoXml.contains("""android:updatePeriodMillis="1800000""""))
        assertTrue(infoXml.contains("""android:initialLayout="@layout/widget_ozay""""))

        val layoutXml = readRepoFile("app/src/main/res/layout/widget_ozay.xml")
        val remoteViewsSafeTags = setOf(
            "LinearLayout",
            "FrameLayout",
            "RelativeLayout",
            "GridLayout",
            "ImageView",
            "TextView",
            "ImageButton",
            "Button",
            "Chronometer",
            "ProgressBar",
            "AnalogClock",
            "ViewFlipper",
            "ListView",
            "GridView",
            "StackView",
            "AdapterViewFlipper",
            "ViewStub",
            "CheckBox",
            "Switch",
            "RadioButton",
            "RadioGroup"
        )
        val tagRegex = Regex("""<([A-Za-z][A-Za-z0-9_.]*)\b""")
        val foundTags = tagRegex.findAll(layoutXml).map { it.groupValues[1] }.toList()
        assertTrue("widget_ozay.xml should contain layout tags", foundTags.isNotEmpty())
        for (tag in foundTags) {
            assertTrue(
                "Unsafe RemoteViews tag <$tag> in widget_ozay.xml",
                tag in remoteViewsSafeTags
            )
        }

        assertTrue(layoutXml.contains("@drawable/widget_ozay_bg"))
        assertTrue(layoutXml.contains("@drawable/ic_widget_mic"))
        assertTrue(layoutXml.contains("@drawable/ic_skydive_star"))
        assertTrue(layoutXml.contains("@drawable/ic_widget_ozay_logo"))
        assertTrue(layoutXml.contains("@+id/widgetChatArea"))
        assertTrue(layoutXml.contains("@+id/widgetBtnVoice"))
        assertTrue(layoutXml.contains("@+id/widgetBtnOrb"))
        assertTrue(layoutXml.contains("@+id/widgetSummary"))
    }

    @Test
    fun manifestStringsMainActivityAndServiceWireWidgetHooks() {
        val manifest = readRepoFile("app/src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("""android:name=".OzayWidgetProvider""""))
        assertTrue(manifest.contains("""android:name="android.appwidget.action.APPWIDGET_UPDATE""""))
        assertTrue(manifest.contains("""android:resource="@xml/ozay_widget_info""""))
        assertTrue(manifest.contains("""android:label="@string/widget_label""""))
        assertTrue(manifest.contains("""android:launchMode="singleTop""""))

        val stringsXml = readRepoFile("app/src/main/res/values/strings.xml")
        assertTrue(stringsXml.contains("Özay &amp; Skydive"))
        assertTrue(
            stringsXml.contains("Özay\\'a sor...") || stringsXml.contains("Özay'a sor...")
        )

        val mainActivity = readRepoFile("app/src/main/java/com/emr9402/ozayskydive/MainActivity.kt")
        assertTrue(mainActivity.contains("override fun onNewIntent("))
        assertTrue(mainActivity.contains("EXTRA_OPEN_CHAT"))
        assertTrue(mainActivity.contains("EXTRA_TRIGGER_SKYDIVE_VOICE"))
        assertTrue(mainActivity.contains("OzayWidgetProvider.requestUpdateAll("))

        val service = readRepoFile("app/src/main/java/com/emr9402/ozayskydive/OzayAccessibilityService.kt")
        assertTrue(service.contains("fun triggerVoiceFromWidget()"))
    }
}
