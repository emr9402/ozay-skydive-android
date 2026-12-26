package com.emr9402.ozayskydive

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Calendar

class OzayWidgetsSuiteTest {

    private fun repoRoot(): File =
        generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/AndroidManifest.xml").exists() }
            ?: throw AssertionError("Repository root not found")

    private fun readRepoFile(relativePath: String): String {
        val file = File(repoRoot(), relativePath)
        assertTrue("Missing file: $relativePath", file.exists())
        return file.readText(Charsets.UTF_8)
    }

    // -------------------------------------------------------------------------
    // Schedule parser tests
    // -------------------------------------------------------------------------

    @Test
    fun parseTodayScheduleActiveLessonAndNextDelta() {
        val raw = """
            {
              "schedProfile": "uni",
              "sched": {
                "Pazartesi": [
                  {"time": "09:00-10:30", "code": "MAT101", "tch": "Dr. Kaya", "room": "B-201"},
                  {"time": "11:00-12:30", "code": "FIZ102", "room": "A-104"},
                  {"time": "14:00-15:00", "code": "BIL103"}
                ]
              }
            }
        """.trimIndent()

        val model = OzayWidgetDataParser.parseTodaySchedule(raw, Calendar.MONDAY, 9 * 60 + 45)
        assertFalse(model.isEmpty)
        assertEquals("Pazartesi", model.dayLabel)
        assertEquals("Üniversite", model.profileLabel)
        assertEquals(3, model.lessons.size)
        assertEquals(0, model.activeIndex)
        assertEquals(1, model.nextIndex)
        assertEquals("Aktif · Sonraki 1 sa 15 dk", model.statusBadge)
        assertEquals("MAT101", model.lessons[0].title)
        assertEquals("Dr. Kaya · B-201", model.lessons[0].detail)

        val visible = OzayWidgetDataParser.selectVisibleLessons(model, maxRows = 2)
        assertEquals(2, visible.size)
        assertEquals("MAT101", visible[0].first.title)
        assertTrue(visible[0].second)
        assertEquals("FIZ102", visible[1].first.title)
        assertFalse(visible[1].second)
    }

    @Test
    fun parseTodayScheduleBeforeFirstAfterLastAndWeekendEmpty() {
        val raw = """
            {
              "schedProfile": "default",
              "sched": {
                "Salı": [
                  {"time": "10:00-11:00", "name": "Tarih"},
                  {"time": "12:00-13:00", "name": "Coğrafya"},
                  {"time": "14:00-15:00", "name": "Kimya"},
                  {"time": "16:00-17:00", "name": "Fizik"},
                  {"time": "18:00-19:00", "name": "Matematik"}
                ]
              }
            }
        """.trimIndent()

        // Before first lesson
        val before = OzayWidgetDataParser.parseTodaySchedule(raw, Calendar.TUESDAY, 9 * 60 + 15)
        assertFalse(before.isEmpty)
        assertEquals("", before.profileLabel)
        assertEquals(-1, before.activeIndex)
        assertEquals(0, before.nextIndex)
        assertEquals("Sonraki 45 dk", before.statusBadge)

        val beforeVisible = OzayWidgetDataParser.selectVisibleLessons(before, maxRows = 3)
        assertEquals(listOf("Tarih", "Coğrafya", "Kimya"), beforeVisible.map { it.first.title })
        assertTrue(beforeVisible.none { it.second })

        // After last lesson
        val after = OzayWidgetDataParser.parseTodaySchedule(raw, Calendar.TUESDAY, 20 * 60)
        assertFalse(after.isEmpty)
        assertEquals(-1, after.activeIndex)
        assertEquals(-1, after.nextIndex)
        assertEquals("Bugünkü dersler bitti", after.statusBadge)

        val afterVisible = OzayWidgetDataParser.selectVisibleLessons(after, maxRows = 2)
        assertEquals(listOf("Fizik", "Matematik"), afterVisible.map { it.first.title })

        // Weekend empty
        val sunday = OzayWidgetDataParser.parseTodaySchedule(raw, Calendar.SUNDAY, 10 * 60)
        assertTrue(sunday.isEmpty)
        assertEquals("Pazar", sunday.dayLabel)
        assertEquals("Bugün ders yok", sunday.statusBadge)
        assertTrue(sunday.lessons.isEmpty())
    }

    @Test
    fun parseTodayScheduleSupportsStringifiedJsonAndSelectVisibleFocusesActiveRow() {
        val innerSched = """
            {"Çarşamba":[
              "08:00-09:00 Edebiyat",
              "09:30-10:30 Biyoloji",
              "11:00-12:00 Matematik",
              "13:00-14:00 Fizik",
              "15:00-16:00 Kimya"
            ]}
        """.trimIndent()
        val raw = JSONObject()
            .put("schedProfile", "uni")
            .put("sched", innerSched)
            .toString()

        val model = OzayWidgetDataParser.parseTodaySchedule(raw, Calendar.WEDNESDAY, 11 * 60 + 20)
        assertFalse(model.isEmpty)
        assertEquals("Üniversite", model.profileLabel)
        assertEquals(2, model.activeIndex)
        assertEquals(3, model.nextIndex)
        assertEquals("Aktif · Sonraki 1 sa 40 dk", model.statusBadge)

        val visible = OzayWidgetDataParser.selectVisibleLessons(model, maxRows = 3)
        assertEquals(listOf("Matematik", "Fizik", "Kimya"), visible.map { it.first.title })
        assertEquals(listOf(true, false, false), visible.map { it.second })
    }

    @Test
    fun formatMinutesDeltaHandlesAllRanges() {
        assertEquals("şimdi", OzayWidgetDataParser.formatMinutesDelta(-5))
        assertEquals("şimdi", OzayWidgetDataParser.formatMinutesDelta(0))
        assertEquals("1 dk", OzayWidgetDataParser.formatMinutesDelta(1))
        assertEquals("45 dk", OzayWidgetDataParser.formatMinutesDelta(45))
        assertEquals("1 sa", OzayWidgetDataParser.formatMinutesDelta(60))
        assertEquals("2 sa", OzayWidgetDataParser.formatMinutesDelta(120))
        assertEquals("1 sa 15 dk", OzayWidgetDataParser.formatMinutesDelta(75))
        assertEquals("3 sa 5 dk", OzayWidgetDataParser.formatMinutesDelta(185))
    }

    // -------------------------------------------------------------------------
    // Tasks parser tests
    // -------------------------------------------------------------------------

    @Test
    fun parseUpcomingTasksExcludesCompletedSortsDueCapsAtFourAndPrefixesSubject() {
        val raw = """
            {
              "homeworks": [
                {"sub": "Fizik", "text": "Biten ödev", "due": "2026-12-20", "done": true},
                {"sub": "Kimya", "text": "Rapor teslimi", "due": "2026-12-30"},
                {"sub": "Matematik", "text": "Matematik: Türev soruları", "due": "2026-12-28"},
                {"sub": "Tarih", "text": "[✓] Özet çıkar", "due": "2026-12-27"}
              ],
              "todos": [
                {"text": "✓ Eski görev", "due": "2026-12-26"},
                {"text": "Kütüphaneye git", "due": "2026-12-29"},
                {"text": "Tarihsiz görev 1"},
                {"text": "Tarihsiz görev 2"},
                "[✓] Tamamlanan metin"
              ]
            }
        """.trimIndent()

        val items = OzayWidgetDataParser.parseUpcomingTasks(raw)
        assertEquals(4, items.size)
        assertEquals("Matematik: Türev soruları", items[0].title)
        assertEquals("2026-12-28", items[0].meta)
        assertTrue(items[0].isHomework)

        assertEquals("Kütüphaneye git", items[1].title)
        assertEquals("2026-12-29", items[1].meta)
        assertFalse(items[1].isHomework)

        assertEquals("Kimya: Rapor teslimi", items[2].title)
        assertEquals("2026-12-30", items[2].meta)
        assertTrue(items[2].isHomework)

        assertEquals("Tarihsiz görev 1", items[3].title)
        assertEquals("Görev", items[3].meta)
        assertFalse(items[3].isHomework)
    }

    // -------------------------------------------------------------------------
    // Notes parser tests
    // -------------------------------------------------------------------------

    @Test
    fun parseLatestOrPinnedNotePrefersPinnedThenNewestThenEmptyPrompt() {
        val withPinned = """
            {
              "notes": [
                {"title": "Yeni Not", "text": "En yeni ama sabit değil", "pinned": false},
                {"ders": "MAT101", "title": "Vize", "text": "Limit kuralları", "pinned": true}
              ]
            }
        """.trimIndent()
        val pinned = OzayWidgetDataParser.parseLatestOrPinnedNote(withPinned)
        assertFalse(pinned.isEmpty)
        assertTrue(pinned.isPinned)
        assertEquals("MAT101 · Vize", pinned.header)
        assertEquals("Limit kuralları", pinned.body)

        val withoutPinned = """
            {
              "notes": [
                {"title": "En Yeni", "text": "Birinci not"},
                {"title": "Daha Eski", "text": "İkinci not"}
              ]
            }
        """.trimIndent()
        val newest = OzayWidgetDataParser.parseLatestOrPinnedNote(withoutPinned)
        assertFalse(newest.isEmpty)
        assertFalse(newest.isPinned)
        assertEquals("En Yeni", newest.header)
        assertEquals("Birinci not", newest.body)

        val empty = OzayWidgetDataParser.parseLatestOrPinnedNote("""{"notes": []}""")
        assertTrue(empty.isEmpty)
        assertFalse(empty.isPinned)
        assertTrue(empty.body.isNotBlank())
    }

    // -------------------------------------------------------------------------
    // Music playlists parser tests
    // -------------------------------------------------------------------------

    @Test
    fun parseTopPlaylistsCapsAtThreeKeepsPlatformAndHandlesEmpty() {
        val raw = """
            {
              "musicPlat": "spotify",
              "playlists": [
                {"name": "Odak", "url": "https://open.spotify.com/playlist/1"},
                {"name": "Koşu", "url": "https://open.spotify.com/playlist/2"},
                {"name": "Akşam", "url": "https://open.spotify.com/playlist/3"},
                {"name": "Fazla Liste", "url": "https://open.spotify.com/playlist/4"}
              ]
            }
        """.trimIndent()
        val model = OzayWidgetDataParser.parseTopPlaylists(raw)
        assertEquals("spotify", model.defaultPlatform)
        assertEquals(3, model.playlists.size)
        assertEquals(listOf("Odak", "Koşu", "Akşam"), model.playlists.map { it.name })

        val empty = OzayWidgetDataParser.parseTopPlaylists("{}")
        assertTrue(empty.playlists.isEmpty())
    }

    // -------------------------------------------------------------------------
    // Merge raw context JSON tests
    // -------------------------------------------------------------------------

    @Test
    fun mergeRawContextJsonPreservesOverwritesRemovesNullAndHandlesMalformed() {
        val existing = """{"cfg":{"model":"gemini-2.5-flash"},"notes":["eski"],"todos":["t1"],"schedProfile":"uni"}"""
        val partial = """{"notes":["yeni"],"homeworks":["h1"]}"""

        val merged1 = JSONObject(OzayWidgetDataParser.mergeRawContextJson(existing, partial))
        assertEquals("gemini-2.5-flash", merged1.getJSONObject("cfg").getString("model"))
        assertEquals("uni", merged1.getString("schedProfile"))
        assertEquals("t1", merged1.getJSONArray("todos").getString(0))
        assertEquals("yeni", merged1.getJSONArray("notes").getString(0))
        assertEquals("h1", merged1.getJSONArray("homeworks").getString(0))

        // Explicit JSON null removes existing key cleanly
        val mergedAfterRemove = JSONObject(
            OzayWidgetDataParser.mergeRawContextJson(merged1.toString(), """{"notes":null}""")
        )
        assertFalse("Expected 'notes' to be removed when incoming value is null", mergedAfterRemove.has("notes"))
        assertTrue(mergedAfterRemove.has("cfg"))
        assertTrue(mergedAfterRemove.has("todos"))
        assertTrue(mergedAfterRemove.has("homeworks"))

        // Explicit JSON null on empty existing state is also omitted
        val mergedFromEmpty = JSONObject(
            OzayWidgetDataParser.mergeRawContextJson("", """{"notes":null,"todos":["t2"]}""")
        )
        assertFalse(mergedFromEmpty.has("notes"))
        assertEquals("t2", mergedFromEmpty.getJSONArray("todos").getString(0))

        // Malformed incoming JSON leaves existing intact
        val unchanged = OzayWidgetDataParser.mergeRawContextJson(existing, "{not-valid-json")
        assertEquals(existing, unchanged)
        val unchangedEmpty = OzayWidgetDataParser.mergeRawContextJson(existing, "   ")
        assertEquals(existing, unchangedEmpty)
    }

    // -------------------------------------------------------------------------
    // PomodoroLogic tests
    // -------------------------------------------------------------------------

    @Test
    fun pomodoroStateMachineCoversFocusCycleResetSwitchAndFormatting() {
        val start = PomodoroState()
        assertEquals(PomodoroPhase.FOCUS, start.phase)
        assertFalse(start.running)
        assertEquals(PomodoroLogic.FOCUS_DURATION_MS, start.remainingMs)
        assertEquals("25:00", PomodoroLogic.formatClock(start.remainingMs))

        // Start at t=1000
        val started = PomodoroLogic.toggleStartPause(start, 1_000L)
        assertTrue(started.running)
        assertEquals(1_000L + PomodoroLogic.FOCUS_DURATION_MS, started.endAtMs)

        // Tick after 10 seconds
        val ticked = PomodoroLogic.resolveCurrent(started, 11_000L)
        assertTrue(ticked.running)
        assertEquals(PomodoroLogic.FOCUS_DURATION_MS - 10_000L, ticked.remainingMs)
        assertEquals("24:50", PomodoroLogic.formatClock(ticked.remainingMs))

        // Pause at t=11000
        val paused = PomodoroLogic.toggleStartPause(ticked, 11_000L)
        assertFalse(paused.running)
        assertEquals(0L, paused.endAtMs)
        assertEquals(PomodoroLogic.FOCUS_DURATION_MS - 10_000L, paused.remainingMs)

        // Resume at t=50000
        val resumed = PomodoroLogic.toggleStartPause(paused, 50_000L)
        assertTrue(resumed.running)
        assertEquals(50_000L + paused.remainingMs, resumed.endAtMs)

        // Finish transitions to BREAK 05:00 paused
        val finished = PomodoroLogic.resolveCurrent(resumed, resumed.endAtMs)
        assertEquals(PomodoroPhase.BREAK, finished.phase)
        assertFalse(finished.running)
        assertEquals(0L, finished.endAtMs)
        assertEquals(PomodoroLogic.BREAK_DURATION_MS, finished.remainingMs)
        assertEquals("05:00", PomodoroLogic.formatClock(finished.remainingMs))

        // Reset restores current phase full duration paused
        val midBreak = PomodoroLogic.toggleStartPause(finished, 200_000L)
        val resetBreak = PomodoroLogic.reset(midBreak)
        assertEquals(PomodoroPhase.BREAK, resetBreak.phase)
        assertFalse(resetBreak.running)
        assertEquals(PomodoroLogic.BREAK_DURATION_MS, resetBreak.remainingMs)

        // Switch phase flips to FOCUS 25:00 paused
        val backToFocus = PomodoroLogic.switchPhase(midBreak)
        assertEquals(PomodoroPhase.FOCUS, backToFocus.phase)
        assertFalse(backToFocus.running)
        assertEquals(PomodoroLogic.FOCUS_DURATION_MS, backToFocus.remainingMs)

        // formatClock ceiling rounding
        assertEquals("00:00", PomodoroLogic.formatClock(-500L))
        assertEquals("00:00", PomodoroLogic.formatClock(0L))
        assertEquals("00:01", PomodoroLogic.formatClock(1L))
        assertEquals("00:01", PomodoroLogic.formatClock(1_000L))
        assertEquals("00:02", PomodoroLogic.formatClock(1_001L))
        assertEquals("00:59", PomodoroLogic.formatClock(58_001L))
        assertEquals("01:00", PomodoroLogic.formatClock(59_001L))
    }

    // -------------------------------------------------------------------------
    // Static XML & Kotlin invariants
    // -------------------------------------------------------------------------

    @Test
    fun widgetLayoutsInfosDrawablesProvidersManifestAndMainActivityMeetInvariants() {
        val cardBg = readRepoFile("app/src/main/res/drawable/widget_card_bg_18dp.xml")
        assertTrue(cardBg.contains("""android:radius="18dp""""))

        val allLayouts = listOf(
            "app/src/main/res/layout/widget_ozay.xml",
            "app/src/main/res/layout/widget_schedule.xml",
            "app/src/main/res/layout/widget_tasks.xml",
            "app/src/main/res/layout/widget_pomodoro.xml",
            "app/src/main/res/layout/widget_music.xml",
            "app/src/main/res/layout/widget_note.xml",
            "app/src/main/res/layout/widget_mini_voice.xml"
        )
        for (layoutPath in allLayouts) {
            val xml = readRepoFile(layoutPath)
            assertFalse("singleLine must not appear in $layoutPath", xml.contains("singleLine", ignoreCase = true))
        }

        val noteLayout = readRepoFile("app/src/main/res/layout/widget_note.xml")
        val noteBodyRegex = Regex("""<TextView\b[^>]*android:id="@\+id/noteBody"[^>]*>""", RegexOption.DOT_MATCHES_ALL)
        val noteBodyTag = noteBodyRegex.find(noteLayout)?.value
        assertNotNull("Expected noteBody TextView in widget_note.xml", noteBodyTag)
        assertTrue(noteBodyTag!!.contains("""android:maxLines="5""""))
        assertTrue(noteBodyTag.contains("""android:ellipsize="end""""))

        val newInfos = listOf(
            "app/src/main/res/xml/schedule_widget_info.xml",
            "app/src/main/res/xml/tasks_widget_info.xml",
            "app/src/main/res/xml/pomodoro_widget_info.xml",
            "app/src/main/res/xml/music_widget_info.xml",
            "app/src/main/res/xml/note_widget_info.xml",
            "app/src/main/res/xml/mini_voice_widget_info.xml"
        )
        for (infoPath in newInfos) {
            val xml = readRepoFile(infoPath)
            assertTrue(
                "Expected updatePeriodMillis=\"1800000\" in $infoPath",
                xml.contains("""android:updatePeriodMillis="1800000"""")
            )
        }

        val providers = listOf(
            "app/src/main/java/com/emr9402/ozayskydive/OzayWidgetProvider.kt",
            "app/src/main/java/com/emr9402/ozayskydive/ScheduleWidgetProvider.kt",
            "app/src/main/java/com/emr9402/ozayskydive/TasksWidgetProvider.kt",
            "app/src/main/java/com/emr9402/ozayskydive/PomodoroWidgetProvider.kt",
            "app/src/main/java/com/emr9402/ozayskydive/MusicWidgetProvider.kt",
            "app/src/main/java/com/emr9402/ozayskydive/NoteWidgetProvider.kt",
            "app/src/main/java/com/emr9402/ozayskydive/MiniVoiceWidgetProvider.kt"
        )
        for (providerPath in providers) {
            val code = readRepoFile(providerPath)
            assertTrue("Missing FLAG_UPDATE_CURRENT in $providerPath", code.contains("FLAG_UPDATE_CURRENT"))
            assertTrue("Missing FLAG_IMMUTABLE in $providerPath", code.contains("FLAG_IMMUTABLE"))
            assertFalse("FLAG_MUTABLE forbidden in $providerPath", code.contains("FLAG_MUTABLE"))
        }

        val manifest = readRepoFile("app/src/main/AndroidManifest.xml")
        val stringsXml = readRepoFile("app/src/main/res/values/strings.xml")
        val expectedReceivers = listOf(
            Triple(".OzayWidgetProvider", "widget_label", "Özay &amp; Skydive"),
            Triple(".ScheduleWidgetProvider", "widget_schedule_label", "Özay Ders Programı"),
            Triple(".TasksWidgetProvider", "widget_tasks_label", "Özay Ödev &amp; Görevler"),
            Triple(".PomodoroWidgetProvider", "widget_pomo_label", "Özay Pomodoro"),
            Triple(".MusicWidgetProvider", "widget_music_label", "Özay Müzik"),
            Triple(".NoteWidgetProvider", "widget_note_label", "Özay Hızlı Not"),
            Triple(".MiniVoiceWidgetProvider", "widget_mini_voice_label_name", "Özay Mikrofon")
        )
        for ((receiverName, labelKey, labelText) in expectedReceivers) {
            assertTrue("Missing receiver $receiverName", manifest.contains("""android:name="$receiverName""""))
            assertTrue("Missing label ref @string/$labelKey", manifest.contains("""android:label="@string/$labelKey""""))
            assertTrue(
                "Missing string $labelKey=$labelText",
                stringsXml.contains("""<string name="$labelKey">$labelText</string>""")
            )
        }

        val mainActivity = readRepoFile("app/src/main/java/com/emr9402/ozayskydive/MainActivity.kt")
        assertTrue(mainActivity.contains("fun updateWidgetData("))
        assertTrue(mainActivity.contains("'schedProfile'"))
        assertTrue(mainActivity.contains("Storage.prototype.setItem"))
        assertTrue(mainActivity.contains("OZAY_WIDGET_HOOK_JS"))
    }
}
