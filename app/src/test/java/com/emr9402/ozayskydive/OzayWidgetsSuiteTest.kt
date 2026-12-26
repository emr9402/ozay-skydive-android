package com.emr9402.ozayskydive

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        assertFalse(start.paused)
        assertFalse(start.isSessionActive)
        assertEquals(25, start.focusMin)
        assertEquals(5, start.breakMin)
        assertEquals(PomodoroLogic.FOCUS_DURATION_MS, start.remainingMs)
        assertEquals("25:00", PomodoroLogic.formatClock(start.remainingMs))

        // Start at t=1000
        val started = PomodoroLogic.startFocus(start, 1_000L)
        assertTrue(started.running)
        assertFalse(started.paused)
        assertTrue(started.isSessionActive)
        assertEquals(1_000L + PomodoroLogic.FOCUS_DURATION_MS, started.endAtMs)

        // Tick after 10 seconds
        val ticked = PomodoroLogic.resolveCurrent(started, 11_000L)
        assertTrue(ticked.running)
        assertEquals(PomodoroLogic.FOCUS_DURATION_MS - 10_000L, ticked.remainingMs)
        assertEquals("24:50", PomodoroLogic.formatClock(ticked.remainingMs))

        // Pause at t=11000
        val paused = PomodoroLogic.toggleStartPause(ticked, 11_000L)
        assertFalse(paused.running)
        assertTrue(paused.paused)
        assertTrue(paused.isSessionActive)
        assertEquals(0L, paused.endAtMs)
        assertEquals(PomodoroLogic.FOCUS_DURATION_MS - 10_000L, paused.remainingMs)

        // Resume at t=50000
        val resumed = PomodoroLogic.toggleStartPause(paused, 50_000L)
        assertTrue(resumed.running)
        assertFalse(resumed.paused)
        assertTrue(resumed.isSessionActive)
        assertEquals(50_000L + paused.remainingMs, resumed.endAtMs)

        // Focus completion auto-starts BREAK (05:00) running with FOCUS_TO_BREAK event
        val focusFinish = PomodoroLogic.resolveWithEvent(resumed, resumed.endAtMs)
        assertEquals(PomodoroFinishEvent.FOCUS_TO_BREAK, focusFinish.event)
        val autoBreak = focusFinish.state
        assertEquals(PomodoroPhase.BREAK, autoBreak.phase)
        assertTrue(autoBreak.running)
        assertFalse(autoBreak.paused)
        assertTrue(autoBreak.isSessionActive)
        assertEquals(resumed.endAtMs + PomodoroLogic.BREAK_DURATION_MS, autoBreak.endAtMs)
        assertEquals(PomodoroLogic.BREAK_DURATION_MS, autoBreak.remainingMs)
        assertEquals("05:00", PomodoroLogic.formatClock(autoBreak.remainingMs))

        // Break completion returns to idle FOCUS with BREAK_COMPLETED event
        val breakFinish = PomodoroLogic.resolveWithEvent(autoBreak, autoBreak.endAtMs)
        assertEquals(PomodoroFinishEvent.BREAK_COMPLETED, breakFinish.event)
        assertEquals(PomodoroPhase.FOCUS, breakFinish.state.phase)
        assertFalse(breakFinish.state.running)
        assertFalse(breakFinish.state.paused)
        assertFalse(breakFinish.state.isSessionActive)
        assertEquals(PomodoroLogic.FOCUS_DURATION_MS, breakFinish.state.remainingMs)

        // Reset returns to idle FOCUS keeping configured durations
        val resetBreak = PomodoroLogic.reset(autoBreak, 200_000L)
        assertEquals(PomodoroPhase.FOCUS, resetBreak.phase)
        assertFalse(resetBreak.running)
        assertFalse(resetBreak.paused)
        assertFalse(resetBreak.isSessionActive)
        assertEquals(PomodoroLogic.FOCUS_DURATION_MS, resetBreak.remainingMs)

        // Switch phase flips to BREAK idle keeping durations
        val switchedToBreak = PomodoroLogic.switchPhase(started, 200_000L)
        assertEquals(PomodoroPhase.BREAK, switchedToBreak.phase)
        assertFalse(switchedToBreak.running)
        assertFalse(switchedToBreak.paused)
        assertEquals(PomodoroLogic.BREAK_DURATION_MS, switchedToBreak.remainingMs)

        val backToFocus = PomodoroLogic.switchPhase(switchedToBreak, 210_000L)
        assertEquals(PomodoroPhase.FOCUS, backToFocus.phase)
        assertFalse(backToFocus.running)
        assertFalse(backToFocus.paused)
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

    @Test
    fun pomodoroDurationOptionsSelectionAndCustom45By10Cycle() {
        assertEquals(
            listOf(5, 10, 15, 20, 25, 30, 35, 40, 45, 50, 55, 60, 75, 90),
            PomodoroLogic.FOCUS_OPTIONS_MIN
        )
        assertEquals(
            listOf(5, 10, 15, 20, 25, 30, 45, 60),
            PomodoroLogic.BREAK_OPTIONS_MIN
        )

        // Selection while idle updates remainingMs for focus and preserves focusMin when selecting break
        val idleFocus = PomodoroLogic.selectFocusMinutes(PomodoroState(), 45, nowMs = 1_000L)
        assertFalse(idleFocus.isSessionActive)
        assertEquals(PomodoroPhase.FOCUS, idleFocus.phase)
        assertEquals(45, idleFocus.focusMin)
        assertEquals(45L * 60_000L, idleFocus.remainingMs)
        assertEquals(0L, idleFocus.endAtMs)
        assertEquals(1_000L, idleFocus.updatedAtMs)

        val idleBoth = PomodoroLogic.selectBreakMinutes(idleFocus, 10, nowMs = 2_000L)
        assertEquals(45, idleBoth.focusMin)
        assertEquals(10, idleBoth.breakMin)
        assertEquals(45L * 60_000L, idleBoth.remainingMs)
        assertEquals(2_000L, idleBoth.updatedAtMs)

        // Start 45 / 10 focus cycle
        val started = PomodoroLogic.startFocus(idleBoth, nowMs = 10_000L)
        assertEquals(PomodoroPhase.FOCUS, started.phase)
        assertTrue(started.running)
        assertFalse(started.paused)
        assertTrue(started.isSessionActive)
        assertEquals(10_000L + 45L * 60_000L, started.endAtMs)

        // Selection while active keeps current timer running without overwriting remainingMs/endAtMs
        val activePickedFocus = PomodoroLogic.selectFocusMinutes(started, 50, nowMs = 15_000L)
        assertEquals(50, activePickedFocus.focusMin)
        assertEquals(started.remainingMs, activePickedFocus.remainingMs)
        assertEquals(started.endAtMs, activePickedFocus.endAtMs)
        val activePickedBreak = PomodoroLogic.selectBreakMinutes(activePickedFocus, 15, nowMs = 16_000L)
        assertEquals(15, activePickedBreak.breakMin)
        assertEquals(started.remainingMs, activePickedBreak.remainingMs)
        assertEquals(started.endAtMs, activePickedBreak.endAtMs)

        // Tick 10 minutes into 45 / 10 focus
        val ticked = PomodoroLogic.resolveCurrent(started, nowMs = 10_000L + 10L * 60_000L)
        assertEquals(35L * 60_000L, ticked.remainingMs)
        assertEquals("35:00", PomodoroLogic.formatClock(ticked.remainingMs))

        // Pause
        val paused = PomodoroLogic.toggleStartPause(ticked, nowMs = 10_000L + 10L * 60_000L)
        assertFalse(paused.running)
        assertTrue(paused.paused)
        assertTrue(paused.isSessionActive)
        assertEquals(0L, paused.endAtMs)
        assertEquals(35L * 60_000L, paused.remainingMs)

        // Resume after 5 minutes
        val resumeAt = 10_000L + 15L * 60_000L
        val resumed = PomodoroLogic.toggleStartPause(paused, nowMs = resumeAt)
        assertTrue(resumed.running)
        assertFalse(resumed.paused)
        assertTrue(resumed.isSessionActive)
        assertEquals(resumeAt + 35L * 60_000L, resumed.endAtMs)

        // Focus completes -> auto-starts Break (10 dk) with FOCUS_TO_BREAK
        val focusDone = PomodoroLogic.resolveWithEvent(resumed, nowMs = resumed.endAtMs)
        assertEquals(PomodoroFinishEvent.FOCUS_TO_BREAK, focusDone.event)
        assertEquals(PomodoroPhase.BREAK, focusDone.state.phase)
        assertTrue(focusDone.state.running)
        assertFalse(focusDone.state.paused)
        assertTrue(focusDone.state.isSessionActive)
        assertEquals(45, focusDone.state.focusMin)
        assertEquals(10, focusDone.state.breakMin)
        assertEquals(10L * 60_000L, focusDone.state.remainingMs)
        assertEquals(resumed.endAtMs + 10L * 60_000L, focusDone.state.endAtMs)

        // Break completes -> returns to idle FOCUS keeping 45 / 10 with BREAK_COMPLETED
        val breakDone = PomodoroLogic.resolveWithEvent(focusDone.state, nowMs = focusDone.state.endAtMs)
        assertEquals(PomodoroFinishEvent.BREAK_COMPLETED, breakDone.event)
        assertEquals(PomodoroPhase.FOCUS, breakDone.state.phase)
        assertFalse(breakDone.state.isSessionActive)
        assertEquals(45, breakDone.state.focusMin)
        assertEquals(10, breakDone.state.breakMin)
        assertEquals(45L * 60_000L, breakDone.state.remainingMs)

        // Asleep past both Focus + Break -> returns idle keeping 45 / 10 with BREAK_COMPLETED
        val sleptPastBoth = PomodoroLogic.resolveWithEvent(
            resumed,
            nowMs = resumed.endAtMs + 10L * 60_000L + 5_000L
        )
        assertEquals(PomodoroFinishEvent.BREAK_COMPLETED, sleptPastBoth.event)
        assertEquals(PomodoroPhase.FOCUS, sleptPastBoth.state.phase)
        assertFalse(sleptPastBoth.state.isSessionActive)
        assertEquals(0L, sleptPastBoth.state.endAtMs)
        assertEquals(45, sleptPastBoth.state.focusMin)
        assertEquals(10, sleptPastBoth.state.breakMin)
        assertEquals(45L * 60_000L, sleptPastBoth.state.remainingMs)

        // Reset from active break returns idle keeping 45 / 10
        val resetState = PomodoroLogic.reset(focusDone.state, nowMs = focusDone.state.endAtMs - 1_000L)
        assertEquals(PomodoroPhase.FOCUS, resetState.phase)
        assertFalse(resetState.running)
        assertFalse(resetState.paused)
        assertFalse(resetState.isSessionActive)
        assertEquals(0L, resetState.endAtMs)
        assertEquals(45, resetState.focusMin)
        assertEquals(10, resetState.breakMin)
        assertEquals(45L * 60_000L, resetState.remainingMs)
    }

    @Test
    fun pomodoroSyncParserParsesWebStructuredStringifiedNullAndIgnoredPayloads() {
        val nowMs = 1_700_000_000_000L
        val baseline = PomodoroState(focusMin = 25, breakMin = 5)

        // Web "pomodoro 45 10" running Focus payload
        val webFocusEnd = nowMs + 2_700_000L
        val webFocusJson = """
            {"timer":{"end":$webFocusEnd,"total":2700000,"label":"Ders (45 dk)","next":{"ms":600000,"label":"Mola (10 dk)"},"paused":false,"rem":2700000}}
        """.trimIndent()
        val parsedFocus = PomodoroSyncParser.parseTimerSyncPayload(webFocusJson, baseline, nowMs)
        assertNotNull(parsedFocus)
        assertEquals(PomodoroPhase.FOCUS, parsedFocus!!.phase)
        assertTrue(parsedFocus.running)
        assertFalse(parsedFocus.paused)
        assertTrue(parsedFocus.isSessionActive)
        assertEquals(45, parsedFocus.focusMin)
        assertEquals(10, parsedFocus.breakMin)
        assertEquals(webFocusEnd, parsedFocus.endAtMs)
        assertEquals(2_700_000L, parsedFocus.remainingMs)

        // Paused web Focus timer
        val pausedWebJson = """
            {"timer":{"end":$webFocusEnd,"total":2700000,"label":"Ders (45 dk)","next":{"ms":600000,"label":"Mola (10 dk)"},"paused":true,"rem":1234000}}
        """.trimIndent()
        val parsedPaused = PomodoroSyncParser.parseTimerSyncPayload(pausedWebJson, baseline, nowMs)
        assertNotNull(parsedPaused)
        assertEquals(PomodoroPhase.FOCUS, parsedPaused!!.phase)
        assertFalse(parsedPaused.running)
        assertTrue(parsedPaused.paused)
        assertTrue(parsedPaused.isSessionActive)
        assertEquals(0L, parsedPaused.endAtMs)
        assertEquals(45, parsedPaused.focusMin)
        assertEquals(10, parsedPaused.breakMin)
        assertEquals(1_234_000L, parsedPaused.remainingMs)

        // Web Mola phase preserves current focusMin and updates breakMin
        val webBreakEnd = nowMs + 600_000L
        val webBreakJson = """
            {"timer":{"end":$webBreakEnd,"total":600000,"label":"Mola (10 dk)","next":null,"paused":false,"rem":600000}}
        """.trimIndent()
        val parsedBreak = PomodoroSyncParser.parseTimerSyncPayload(
            webBreakJson,
            PomodoroState(focusMin = 45, breakMin = 5),
            nowMs
        )
        assertNotNull(parsedBreak)
        assertEquals(PomodoroPhase.BREAK, parsedBreak!!.phase)
        assertTrue(parsedBreak.running)
        assertFalse(parsedBreak.paused)
        assertEquals(45, parsedBreak.focusMin)
        assertEquals(10, parsedBreak.breakMin)
        assertEquals(webBreakEnd, parsedBreak.endAtMs)
        assertEquals(600_000L, parsedBreak.remainingMs)

        // Explicit structured top-level payload
        val structuredEnd = nowMs + 300_000L
        val structuredJson = """
            {"running":true,"phase":"break","endTime":$structuredEnd,"remainingMs":300000,"focusMin":50,"breakMin":15}
        """.trimIndent()
        val parsedStructured = PomodoroSyncParser.parseTimerSyncPayload(structuredJson, baseline, nowMs)
        assertNotNull(parsedStructured)
        assertEquals(PomodoroPhase.BREAK, parsedStructured!!.phase)
        assertTrue(parsedStructured.running)
        assertEquals(50, parsedStructured.focusMin)
        assertEquals(15, parsedStructured.breakMin)
        assertEquals(structuredEnd, parsedStructured.endAtMs)
        assertEquals(300_000L, parsedStructured.remainingMs)

        // Explicit {"timer":null} stops session while preserving configured durations
        val stopped = PomodoroSyncParser.parseTimerSyncPayload("""{"timer":null}""", parsedFocus, nowMs)
        assertNotNull(stopped)
        assertEquals(PomodoroPhase.FOCUS, stopped!!.phase)
        assertFalse(stopped.running)
        assertFalse(stopped.paused)
        assertFalse(stopped.isSessionActive)
        assertEquals(45, stopped.focusMin)
        assertEquals(10, stopped.breakMin)

        // Payloads without timer keys are ignored
        assertNull(PomodoroSyncParser.parseTimerSyncPayload("""{"notes":["merhaba"]}""", parsedFocus, nowMs))
        assertNull(PomodoroSyncParser.parseTimerSyncPayload("""{}""", parsedFocus, nowMs))

        // Stringified "timer" JSON works cleanly
        val innerTimer = JSONObject()
            .put("end", nowMs + 1_800_000L)
            .put("total", 1_800_000L)
            .put("label", "Ders (30 dk)")
            .put("next", JSONObject().put("ms", 300_000L).put("label", "Mola (5 dk)"))
            .put("paused", false)
            .put("rem", 1_800_000L)
            .toString()
        val stringifiedPayload = JSONObject().put("timer", innerTimer).toString()
        val parsedStringified = PomodoroSyncParser.parseTimerSyncPayload(stringifiedPayload, baseline, nowMs)
        assertNotNull(parsedStringified)
        assertEquals(PomodoroPhase.FOCUS, parsedStringified!!.phase)
        assertTrue(parsedStringified.running)
        assertEquals(30, parsedStringified.focusMin)
        assertEquals(5, parsedStringified.breakMin)

        // Malformed JSON and stringified malformed timer are ignored safely
        assertNull(PomodoroSyncParser.parseTimerSyncPayload("{not-json", baseline, nowMs))
        assertNull(PomodoroSyncParser.parseTimerSyncPayload("", baseline, nowMs))
        assertNull(PomodoroSyncParser.parseTimerSyncPayload(null, baseline, nowMs))
        assertNull(PomodoroSyncParser.parseTimerSyncPayload("""{"timer":"{bad"}""", baseline, nowMs))
    }

    @Test
    fun pomodoroSyncParserToWebTimerJsonMatchesOzayWebSchema() {
        val nowMs = 1_700_000_000_000L

        // Idle returns null
        assertNull(PomodoroSyncParser.toWebTimerJson(PomodoroState(focusMin = 45, breakMin = 10), nowMs))

        // Running Focus includes next Break object and paused=false
        val runningFocus = PomodoroLogic.startFocus(
            PomodoroState(focusMin = 45, breakMin = 10),
            nowMs
        )
        val runningFocusJson = PomodoroSyncParser.toWebTimerJson(runningFocus, nowMs + 5_000L)
        assertNotNull(runningFocusJson)
        val focusObj = JSONObject(runningFocusJson!!)
        assertEquals(2_700_000L, focusObj.getLong("total"))
        assertEquals(2_695_000L, focusObj.getLong("rem"))
        assertEquals(nowMs + 2_700_000L, focusObj.getLong("end"))
        assertEquals("Ders (45 dk)", focusObj.getString("label"))
        assertFalse(focusObj.getBoolean("paused"))
        val nextObj = focusObj.getJSONObject("next")
        assertEquals(600_000L, nextObj.getLong("ms"))
        assertEquals("Mola (10 dk)", nextObj.getString("label"))

        // Paused Focus emits paused=true and preserves remaining time
        val pausedFocus = PomodoroLogic.toggleStartPause(runningFocus, nowMs + 10_000L)
        val pausedFocusJson = PomodoroSyncParser.toWebTimerJson(pausedFocus, nowMs + 50_000L)
        assertNotNull(pausedFocusJson)
        val pausedObj = JSONObject(pausedFocusJson!!)
        assertEquals(2_700_000L, pausedObj.getLong("total"))
        assertEquals(2_690_000L, pausedObj.getLong("rem"))
        assertEquals("Ders (45 dk)", pausedObj.getString("label"))
        assertTrue(pausedObj.getBoolean("paused"))
        assertEquals(600_000L, pausedObj.getJSONObject("next").getLong("ms"))

        // Running Break emits next=null and Mola label
        val runningBreak = PomodoroLogic.resolveCurrent(runningFocus, runningFocus.endAtMs)
        val runningBreakJson = PomodoroSyncParser.toWebTimerJson(runningBreak, runningFocus.endAtMs)
        assertNotNull(runningBreakJson)
        val breakObj = JSONObject(runningBreakJson!!)
        assertEquals(600_000L, breakObj.getLong("total"))
        assertEquals(600_000L, breakObj.getLong("rem"))
        assertEquals(runningFocus.endAtMs + 600_000L, breakObj.getLong("end"))
        assertEquals("Mola (10 dk)", breakObj.getString("label"))
        assertTrue(breakObj.isNull("next"))
        assertFalse(breakObj.getBoolean("paused"))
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
            "app/src/main/res/layout/widget_pomodoro_duration_item.xml",
            "app/src/main/res/layout/widget_music.xml",
            "app/src/main/res/layout/widget_note.xml",
            "app/src/main/res/layout/widget_mini_voice.xml"
        )
        for (layoutPath in allLayouts) {
            val xml = readRepoFile(layoutPath)
            assertFalse("singleLine must not appear in $layoutPath", xml.contains("singleLine", ignoreCase = true))
        }

        val pomoLayout = readRepoFile("app/src/main/res/layout/widget_pomodoro.xml")
        for (requiredId in listOf("pomoFocusList", "pomoBreakList", "pomoStartBtn", "pomoToggleBtn", "pomoResetBtn")) {
            assertTrue("Missing $requiredId in widget_pomodoro.xml", pomoLayout.contains("@+id/$requiredId"))
        }
        val forbiddenArrowSymbols = listOf("▲", "▼", "◀", "▶", "←", "→", "‹", "›", "&lt;", "&gt;")
        for (symbol in forbiddenArrowSymbols) {
            assertFalse("Forbidden arrow symbol '$symbol' in widget_pomodoro.xml", pomoLayout.contains(symbol))
        }
        assertFalse(
            "Forbidden +/-/</> button text in widget_pomodoro.xml",
            Regex("""android:text\s*=\s*"\s*[<>+\-]\s*"""").containsMatchIn(pomoLayout)
        )
        assertFalse("ImageButton forbidden in widget_pomodoro.xml", pomoLayout.contains("ImageButton"))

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

        val nonTemplateProviders = listOf(
            "app/src/main/java/com/emr9402/ozayskydive/OzayWidgetProvider.kt",
            "app/src/main/java/com/emr9402/ozayskydive/ScheduleWidgetProvider.kt",
            "app/src/main/java/com/emr9402/ozayskydive/TasksWidgetProvider.kt",
            "app/src/main/java/com/emr9402/ozayskydive/MusicWidgetProvider.kt",
            "app/src/main/java/com/emr9402/ozayskydive/NoteWidgetProvider.kt",
            "app/src/main/java/com/emr9402/ozayskydive/MiniVoiceWidgetProvider.kt"
        )
        for (providerPath in nonTemplateProviders) {
            val code = readRepoFile(providerPath)
            assertTrue("Missing FLAG_UPDATE_CURRENT in $providerPath", code.contains("FLAG_UPDATE_CURRENT"))
            assertTrue("Missing FLAG_IMMUTABLE in $providerPath", code.contains("FLAG_IMMUTABLE"))
            assertFalse("FLAG_MUTABLE forbidden in $providerPath", code.contains("FLAG_MUTABLE"))
        }

        val pomoProvider = readRepoFile("app/src/main/java/com/emr9402/ozayskydive/PomodoroWidgetProvider.kt")
        for (requiredToken in listOf(
            "FLAG_IMMUTABLE",
            "FLAG_UPDATE_CURRENT",
            "FLAG_MUTABLE",
            "setPendingIntentTemplate",
            "notifyAppWidgetViewDataChanged",
            "PomodoroDurationService",
            "Intent(context, PomodoroWidgetProvider::class.java)"
        )) {
            assertTrue("Missing $requiredToken in PomodoroWidgetProvider.kt", pomoProvider.contains(requiredToken))
        }

        val manifest = readRepoFile("app/src/main/AndroidManifest.xml")
        assertTrue(
            "Missing PomodoroDurationService in AndroidManifest.xml",
            manifest.contains("PomodoroDurationService")
        )
        assertTrue(
            "Missing BIND_REMOTEVIEWS permission in AndroidManifest.xml",
            manifest.contains("android.permission.BIND_REMOTEVIEWS")
        )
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
        assertTrue(mainActivity.contains("'timer'"))
        assertTrue(mainActivity.contains("Storage.prototype.setItem"))
        assertTrue(mainActivity.contains("OZAY_WIDGET_HOOK_JS"))
        assertTrue(mainActivity.contains("PomodoroSyncParser"))
        assertTrue(mainActivity.contains("PomodoroWidgetProvider"))
        assertTrue(mainActivity.contains("__ozaySuppressTimerSync"))
    }
}
