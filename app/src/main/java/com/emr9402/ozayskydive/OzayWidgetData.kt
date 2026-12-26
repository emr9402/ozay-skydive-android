package com.emr9402.ozayskydive

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

data class ScheduleLesson(
    val time: String,
    val startMin: Int,
    val endMin: Int,
    val title: String,
    val detail: String = ""
)

data class ScheduleWidgetModel(
    val dayLabel: String,
    val profileLabel: String,
    val statusBadge: String,
    val lessons: List<ScheduleLesson>,
    val activeIndex: Int,
    val nextIndex: Int,
    val isEmpty: Boolean
)

data class TaskWidgetItem(
    val title: String,
    val meta: String,
    val isHomework: Boolean
)

data class NoteWidgetModel(
    val header: String,
    val body: String,
    val isPinned: Boolean,
    val isEmpty: Boolean
)

data class MusicWidgetModel(
    val playlists: List<OzayPlaylist>,
    val defaultPlatform: String
)

enum class PomodoroPhase { FOCUS, BREAK }

enum class PomodoroFinishEvent { NONE, FOCUS_TO_BREAK, BREAK_COMPLETED }

data class PomodoroState(
    val phase: PomodoroPhase = PomodoroPhase.FOCUS,
    val running: Boolean = false,
    val paused: Boolean = false,
    val endAtMs: Long = 0L,
    val remainingMs: Long = 25L * 60L * 1000L,
    val focusMin: Int = 25,
    val breakMin: Int = 5,
    val updatedAtMs: Long = 0L
) {
    val isSessionActive: Boolean get() = running || paused
}

data class PomodoroResolution(
    val state: PomodoroState,
    val event: PomodoroFinishEvent = PomodoroFinishEvent.NONE
)

/**
 * Pure-JVM widget data parser (no Android framework calls) so unit tests
 * can run directly on the JVM without Robolectric.
 */
object OzayWidgetDataParser {

    private const val UNPARSED_MIN = -1
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val TIME_RANGE_REGEX = Regex("(\\d{1,2}):(\\d{2})\\s*[-–]\\s*(\\d{1,2}):(\\d{2})")
    private val ISO_DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}")
    private val COMPLETED_PREFIXES = listOf("[✓]", "✓", "☑", "[x]", "[X]")

    private val EMPTY_NOTE = NoteWidgetModel(
        header = "Hızlı Not",
        body = "Henüz not eklenmedi. Eklemek için dokun.",
        isPinned = false,
        isEmpty = true
    )

    private data class DayMeta(val label: String, val aliases: Set<String>)

    private val DAY_META: Map<Int, DayMeta> = mapOf(
        Calendar.MONDAY to DayMeta("Pazartesi", setOf("pazartesi", "pzt", "mon", "monday")),
        Calendar.TUESDAY to DayMeta("Salı", setOf("sali", "sal", "tue", "tuesday")),
        Calendar.WEDNESDAY to DayMeta("Çarşamba", setOf("carsamba", "car", "wed", "wednesday")),
        Calendar.THURSDAY to DayMeta("Perşembe", setOf("persembe", "per", "thu", "thursday")),
        Calendar.FRIDAY to DayMeta("Cuma", setOf("cuma", "cum", "fri", "friday")),
        Calendar.SATURDAY to DayMeta("Cumartesi", setOf("cumartesi", "cmt", "sat", "saturday")),
        Calendar.SUNDAY to DayMeta("Pazar", setOf("pazar", "paz", "sun", "sunday"))
    )

    private data class IndexedTask(
        val item: TaskWidgetItem,
        val due: String,
        val sortBucket: Int,
        val order: Int
    )

    private data class NoteEntry(
        val header: String,
        val body: String,
        val isPinned: Boolean
    )

    fun parseTodaySchedule(
        rawJson: String?,
        dayOfWeekCalendar: Int,
        nowMinutesOfDay: Int
    ): ScheduleWidgetModel {
        val dayMeta = DAY_META[dayOfWeekCalendar]
        val dayLabel = dayMeta?.label ?: "Bugün"

        val root = parseJsonObjectOrNull(rawJson)
            ?: return ScheduleWidgetModel(
                dayLabel = dayLabel,
                profileLabel = "",
                statusBadge = "Bugün ders yok",
                lessons = emptyList(),
                activeIndex = -1,
                nextIndex = -1,
                isEmpty = true
            )

        val profileLabel = formatProfileLabel(unwrapStringValue(root.opt("schedProfile")))
        val schedRaw = unwrapJsonValue(root.opt("sched"))
        val aliases = dayMeta?.aliases ?: emptySet()

        val rawLessons = if (aliases.isNotEmpty()) {
            extractLessonsForDay(schedRaw, aliases)
        } else {
            emptyList()
        }

        val lessons = rawLessons.sortedBy { lesson ->
            if (lesson.startMin >= 0) lesson.startMin else Int.MAX_VALUE
        }

        if (lessons.isEmpty()) {
            return ScheduleWidgetModel(
                dayLabel = dayLabel,
                profileLabel = profileLabel,
                statusBadge = "Bugün ders yok",
                lessons = emptyList(),
                activeIndex = -1,
                nextIndex = -1,
                isEmpty = true
            )
        }

        val activeIndex = lessons.indexOfFirst {
            it.startMin >= 0 && it.endMin > it.startMin && nowMinutesOfDay in it.startMin until it.endMin
        }
        val nextIndex = lessons.indexOfFirst {
            it.startMin >= 0 && it.startMin > nowMinutesOfDay
        }

        val statusBadge = when {
            activeIndex >= 0 && nextIndex >= 0 ->
                "Aktif · Sonraki ${formatMinutesDelta(lessons[nextIndex].startMin - nowMinutesOfDay)}"
            activeIndex >= 0 ->
                "Aktif · Sonraki ders yok"
            nextIndex >= 0 ->
                "Sonraki ${formatMinutesDelta(lessons[nextIndex].startMin - nowMinutesOfDay)}"
            else ->
                "Bugünkü dersler bitti"
        }

        return ScheduleWidgetModel(
            dayLabel = dayLabel,
            profileLabel = profileLabel,
            statusBadge = statusBadge,
            lessons = lessons,
            activeIndex = activeIndex,
            nextIndex = nextIndex,
            isEmpty = false
        )
    }

    fun selectVisibleLessons(
        model: ScheduleWidgetModel,
        maxRows: Int = 4
    ): List<Pair<ScheduleLesson, Boolean>> {
        if (maxRows <= 0 || model.lessons.isEmpty()) return emptyList()
        val startIdx = when {
            model.activeIndex in model.lessons.indices -> model.activeIndex
            model.nextIndex in model.lessons.indices -> model.nextIndex
            else -> (model.lessons.size - maxRows).coerceAtLeast(0)
        }
        val endIdx = (startIdx + maxRows).coerceAtMost(model.lessons.size)
        return (startIdx until endIdx).map { idx ->
            model.lessons[idx] to (idx == model.activeIndex)
        }
    }

    fun formatMinutesDelta(minutes: Int): String {
        if (minutes <= 0) return "şimdi"
        if (minutes < 60) return "$minutes dk"
        val h = minutes / 60
        val m = minutes % 60
        return if (m == 0) "$h sa" else "$h sa $m dk"
    }

    fun parseUpcomingTasks(rawJson: String?, maxItems: Int = 4): List<TaskWidgetItem> {
        if (maxItems <= 0) return emptyList()
        val root = parseJsonObjectOrNull(rawJson) ?: return emptyList()

        val collected = ArrayList<IndexedTask>()
        collectTasks(unwrapJsonValue(root.opt("homeworks")), isHomework = true, out = collected)
        collectTasks(unwrapJsonValue(root.opt("todos")), isHomework = false, out = collected)

        if (collected.isEmpty()) return emptyList()

        val sorted = collected.sortedWith(
            compareBy<IndexedTask> { it.sortBucket }
                .thenBy { if (it.sortBucket < 2) it.due else "" }
                .thenBy { it.order }
        )
        return sorted.take(maxItems).map { it.item }
    }

    fun parseLatestOrPinnedNote(rawJson: String?): NoteWidgetModel {
        val root = parseJsonObjectOrNull(rawJson) ?: return EMPTY_NOTE
        val notesRaw = unwrapJsonValue(root.opt("notes")) ?: return EMPTY_NOTE

        val entries = ArrayList<NoteEntry>()
        when (notesRaw) {
            is JSONArray -> {
                for (i in 0 until notesRaw.length()) {
                    val entry = parseNoteElement(unwrapJsonValue(notesRaw.opt(i)))
                    if (entry != null) entries.add(entry)
                }
            }
            is JSONObject -> {
                val entry = parseNoteElement(notesRaw)
                if (entry != null) entries.add(entry)
            }
            is String -> {
                for (line in notesRaw.split(Regex("\\r?\\n"))) {
                    val trimmed = line.trim()
                    if (trimmed.isNotEmpty()) {
                        entries.add(NoteEntry(header = "Hızlı Not", body = trimmed, isPinned = false))
                    }
                }
            }
        }

        val chosen = entries.firstOrNull { it.isPinned } ?: entries.firstOrNull() ?: return EMPTY_NOTE
        return NoteWidgetModel(
            header = chosen.header,
            body = chosen.body,
            isPinned = chosen.isPinned,
            isEmpty = false
        )
    }

    fun parseTopPlaylists(rawJson: String?, maxItems: Int = 3): MusicWidgetModel {
        val snap = OzayContextParser.parseSnapshot(rawJson)
        val limit = maxItems.coerceAtLeast(0)
        return MusicWidgetModel(
            playlists = snap.playlists.take(limit),
            defaultPlatform = snap.musicPlat
        )
    }

    fun mergeRawContextJson(existingRaw: String?, incomingRaw: String?): String {
        val incomingObj = parseJsonObjectOrNull(incomingRaw) ?: return existingRaw.orEmpty()
        val existingObj = parseJsonObjectOrNull(existingRaw)

        val merged = JSONObject()
        if (existingObj != null) {
            val existingKeys = existingObj.keys()
            while (existingKeys.hasNext()) {
                val key = existingKeys.next() ?: continue
                val value = existingObj.opt(key)
                if (value != null && value !== JSONObject.NULL) {
                    merged.put(key, value)
                }
            }
        }
        val incomingKeys = incomingObj.keys()
        while (incomingKeys.hasNext()) {
            val key = incomingKeys.next() ?: continue
            val value = incomingObj.opt(key)
            if (value == null || value === JSONObject.NULL) {
                merged.remove(key)
            } else {
                merged.put(key, value)
            }
        }
        return merged.toString()
    }

    private fun extractLessonsForDay(schedRaw: Any?, dayAliases: Set<String>): List<ScheduleLesson> {
        val result = ArrayList<ScheduleLesson>()
        when (schedRaw) {
            is JSONObject -> {
                val keys = schedRaw.keys()
                while (keys.hasNext()) {
                    val rawKey = keys.next() ?: continue
                    val foldedKey = TurkishText.foldTrCompact(rawKey)
                    if (foldedKey !in dayAliases) continue
                    appendLessonsFromValue(unwrapJsonValue(schedRaw.opt(rawKey)), result)
                }
            }
            is JSONArray -> {
                for (i in 0 until schedRaw.length()) {
                    val elem = unwrapJsonValue(schedRaw.opt(i)) as? JSONObject ?: continue
                    val dayText = elem.optSafeStringFirst("day", "gun")
                    if (TurkishText.foldTrCompact(dayText) !in dayAliases) continue
                    val nested = unwrapJsonValue(
                        elem.opt("lessons") ?: elem.opt("dersler") ?: elem.opt("items")
                    )
                    if (nested != null) {
                        appendLessonsFromValue(nested, result)
                    } else {
                        parseLessonObject(elem)?.let(result::add)
                    }
                }
            }
        }
        return result
    }

    private fun appendLessonsFromValue(value: Any?, out: MutableList<ScheduleLesson>) {
        when (value) {
            is JSONArray -> {
                for (i in 0 until value.length()) {
                    val elem = unwrapJsonValue(value.opt(i)) ?: continue
                    when (elem) {
                        is JSONObject -> parseLessonObject(elem)?.let(out::add)
                        else -> parseLessonString(elem.toString())?.let(out::add)
                    }
                }
            }
            is JSONObject -> parseLessonObject(value)?.let(out::add)
            is String -> {
                for (line in value.split(Regex("\\r?\\n"))) {
                    parseLessonString(line)?.let(out::add)
                }
            }
        }
    }

    private fun parseLessonObject(obj: JSONObject): ScheduleLesson? {
        val time = obj.optSafeStringFirst("time", "saat", "hour")
        val rawTitle = obj.optSafeStringFirst("code", "name", "title", "subject", "ders", "lesson", "text")
        val teacher = obj.optSafeStringFirst("tch", "teacher", "hoca")
        val room = obj.optSafeStringFirst("room", "salon", "sinif", "place", "yer")

        val detail = listOf(teacher, room)
            .filter { it.isNotBlank() }
            .joinToString(" · ")

        if (time.isBlank() && rawTitle.isBlank() && detail.isBlank()) {
            return null
        }

        val (startMin, endMin) = parseTimeRangeMinutes(time)
        val title = rawTitle.ifBlank { "Ders" }.replace(WHITESPACE_REGEX, " ").trim()
        return ScheduleLesson(
            time = time.replace(WHITESPACE_REGEX, " ").trim(),
            startMin = startMin,
            endMin = endMin,
            title = title,
            detail = detail.replace(WHITESPACE_REGEX, " ").trim()
        )
    }

    private fun parseLessonString(raw: String): ScheduleLesson? {
        val cleaned = raw.trim().replace(WHITESPACE_REGEX, " ")
        if (cleaned.isEmpty()) return null
        val match = TIME_RANGE_REGEX.find(cleaned)
        return if (match != null) {
            val timeStr = match.value.trim()
            val (startMin, endMin) = parseTimeRangeMinutes(timeStr)
            val title = cleaned.removeRange(match.range).trim().trim('-', '–', '·', ':').trim()
            ScheduleLesson(
                time = timeStr,
                startMin = startMin,
                endMin = endMin,
                title = title.ifBlank { "Ders" }
            )
        } else {
            ScheduleLesson(
                time = "",
                startMin = UNPARSED_MIN,
                endMin = UNPARSED_MIN,
                title = cleaned
            )
        }
    }

    private fun parseTimeRangeMinutes(time: String): Pair<Int, Int> {
        if (time.isBlank()) return UNPARSED_MIN to UNPARSED_MIN
        val match = TIME_RANGE_REGEX.find(time) ?: return UNPARSED_MIN to UNPARSED_MIN
        val sh = match.groupValues[1].toIntOrNull() ?: return UNPARSED_MIN to UNPARSED_MIN
        val sm = match.groupValues[2].toIntOrNull() ?: return UNPARSED_MIN to UNPARSED_MIN
        val eh = match.groupValues[3].toIntOrNull() ?: return UNPARSED_MIN to UNPARSED_MIN
        val em = match.groupValues[4].toIntOrNull() ?: return UNPARSED_MIN to UNPARSED_MIN
        if (sh !in 0..23 || sm !in 0..59 || eh !in 0..23 || em !in 0..59) {
            return UNPARSED_MIN to UNPARSED_MIN
        }
        return (sh * 60 + sm) to (eh * 60 + em)
    }

    private fun formatProfileLabel(rawProfile: String): String {
        val trimmed = rawProfile.trim()
        if (trimmed.isEmpty()) return ""
        val folded = TurkishText.foldTrCompact(trimmed)
        return when {
            folded == "uni" || folded.contains("univ") -> "Üniversite"
            folded == "default" || folded == "varsayilan" -> ""
            folded.contains("lise") -> "Lise"
            else -> trimmed
        }
    }

    private fun collectTasks(raw: Any?, isHomework: Boolean, out: MutableList<IndexedTask>) {
        when (raw) {
            is JSONArray -> {
                for (i in 0 until raw.length()) {
                    val elem = unwrapJsonValue(raw.opt(i)) ?: continue
                    val task = when (elem) {
                        is JSONObject -> parseTaskObject(elem, isHomework)
                        else -> parseTaskString(elem.toString(), isHomework)
                    } ?: continue
                    out.add(toIndexedTask(task.first, task.second, out.size))
                }
            }
            is JSONObject -> {
                val task = parseTaskObject(raw, isHomework) ?: return
                out.add(toIndexedTask(task.first, task.second, out.size))
            }
            is String -> {
                for (line in raw.split(Regex("\\r?\\n"))) {
                    val task = parseTaskString(line, isHomework) ?: continue
                    out.add(toIndexedTask(task.first, task.second, out.size))
                }
            }
        }
    }

    private fun parseTaskObject(obj: JSONObject, isHomework: Boolean): Pair<TaskWidgetItem, String>? {
        if (obj.optBooleanStrict("done")) return null
        val sub = if (isHomework) obj.optSafeStringFirst("sub", "subject", "ders") else ""
        val text = obj.optSafeStringFirst("text", "title", "name", "content", "desc")
        val due = obj.optSafeStringFirst("due", "date", "tarih")

        val cleanText = text.replace(WHITESPACE_REGEX, " ").trim()
        val cleanSub = sub.replace(WHITESPACE_REGEX, " ").trim()
        if (cleanText.isNotEmpty() && isCompletedText(cleanText)) return null
        if (cleanText.isEmpty() && cleanSub.isEmpty()) return null

        val title = when {
            cleanSub.isNotEmpty() && cleanText.isNotEmpty() -> {
                if (hasSubjectPrefix(cleanText, cleanSub)) cleanText else "$cleanSub: $cleanText"
            }
            cleanText.isNotEmpty() -> cleanText
            else -> cleanSub
        }

        val defaultMeta = if (isHomework) "Ödev" else "Görev"
        val cleanDue = due.replace(WHITESPACE_REGEX, " ").trim()
        return TaskWidgetItem(
            title = title,
            meta = cleanDue.ifBlank { defaultMeta },
            isHomework = isHomework
        ) to cleanDue
    }

    private fun parseTaskString(raw: String, isHomework: Boolean): Pair<TaskWidgetItem, String>? {
        val cleaned = raw.trim().replace(WHITESPACE_REGEX, " ")
        if (cleaned.isEmpty() || isCompletedText(cleaned)) return null
        val defaultMeta = if (isHomework) "Ödev" else "Görev"
        return TaskWidgetItem(
            title = cleaned,
            meta = defaultMeta,
            isHomework = isHomework
        ) to ""
    }

    private fun toIndexedTask(item: TaskWidgetItem, due: String, order: Int): IndexedTask {
        val bucket = when {
            due.isBlank() -> 2
            ISO_DATE_REGEX.containsMatchIn(due) -> 0
            else -> 1
        }
        return IndexedTask(item = item, due = due, sortBucket = bucket, order = order)
    }

    private fun isCompletedText(trimmed: String): Boolean =
        COMPLETED_PREFIXES.any { prefix -> trimmed.startsWith(prefix) }

    private fun hasSubjectPrefix(text: String, sub: String): Boolean {
        val subLower = TurkishText.foldTrLower(sub)
        val textLower = TurkishText.foldTrLower(text)
        if (subLower.isEmpty()) return false
        return textLower == subLower ||
            textLower.startsWith("$subLower:") ||
            textLower.startsWith("$subLower :") ||
            textLower.startsWith("$subLower-") ||
            textLower.startsWith("$subLower -") ||
            textLower.startsWith("$subLower–") ||
            textLower.startsWith("$subLower –")
    }

    private fun parseNoteElement(elem: Any?): NoteEntry? {
        if (elem == null) return null
        return when (elem) {
            is JSONObject -> {
                val isPinned = elem.optBooleanOrFlag("pinned") || elem.optBooleanOrFlag("pin")
                val ders = elem.optSafeStringFirst("ders", "subject")
                val tip = elem.optSafeStringFirst("tip", "type", "category")
                val title = elem.optSafeStringFirst("title", "name", "baslik")
                val body = elem.optSafeStringFirst("text", "content", "body", "desc")

                val headerParts = ArrayList<String>(3)
                val seenFolded = HashSet<String>(3)
                for (part in listOf(ders, tip, title)) {
                    val trimmed = part.trim()
                    if (trimmed.isEmpty()) continue
                    val folded = TurkishText.foldTrWords(trimmed)
                    if (seenFolded.add(folded)) {
                        headerParts.add(trimmed)
                    }
                }

                if (body.isBlank() && headerParts.isEmpty()) return null
                if (body.isBlank()) {
                    return NoteEntry(
                        header = "Hızlı Not",
                        body = headerParts.joinToString(" · "),
                        isPinned = isPinned
                    )
                }

                NoteEntry(
                    header = if (headerParts.isNotEmpty()) headerParts.joinToString(" · ") else "Hızlı Not",
                    body = body,
                    isPinned = isPinned
                )
            }
            else -> {
                val text = elem.toString().trim()
                if (text.isEmpty()) null else NoteEntry(header = "Hızlı Not", body = text, isPinned = false)
            }
        }
    }

    private fun parseJsonObjectOrNull(rawJson: String?): JSONObject? {
        val trimmed = rawJson?.trim().orEmpty()
        if (trimmed.isEmpty() || !trimmed.startsWith('{')) return null
        return try {
            JSONObject(trimmed)
        } catch (_: Exception) {
            null
        }
    }

    private fun unwrapJsonValue(raw: Any?): Any? {
        if (raw == null || raw === JSONObject.NULL) return null
        if (raw is JSONArray || raw is JSONObject) return raw
        if (raw is String) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return null
            if (trimmed.startsWith('[')) {
                return try {
                    JSONArray(trimmed)
                } catch (_: Exception) {
                    trimmed
                }
            }
            if (trimmed.startsWith('{')) {
                return try {
                    JSONObject(trimmed)
                } catch (_: Exception) {
                    trimmed
                }
            }
            if (trimmed.length >= 2 && trimmed.startsWith('"') && trimmed.endsWith('"')) {
                return try {
                    JSONArray("[$trimmed]").optString(0, "").trim().ifEmpty { null }
                } catch (_: Exception) {
                    trimmed
                }
            }
            return trimmed
        }
        return raw
    }

    private fun unwrapStringValue(raw: Any?): String {
        val unwrapped = unwrapJsonValue(raw) ?: return ""
        return when (unwrapped) {
            is JSONObject, is JSONArray -> ""
            else -> unwrapped.toString().trim()
        }
    }

    private fun JSONObject.optSafeString(key: String): String {
        if (!has(key) || isNull(key)) return ""
        val value = opt(key) ?: return ""
        return when (value) {
            is JSONObject, is JSONArray -> ""
            else -> value.toString().trim()
        }
    }

    private fun JSONObject.optSafeStringFirst(vararg keys: String): String {
        for (key in keys) {
            val value = optSafeString(key)
            if (value.isNotBlank()) return value
        }
        return ""
    }

    private fun JSONObject.optBooleanStrict(key: String): Boolean {
        if (!has(key) || isNull(key)) return false
        return when (val value = opt(key)) {
            is Boolean -> value
            is String -> value.trim().equals("true", ignoreCase = true)
            else -> false
        }
    }

    private fun JSONObject.optBooleanOrFlag(key: String): Boolean {
        if (!has(key) || isNull(key)) return false
        return when (val value = opt(key)) {
            is Boolean -> value
            is Number -> value.toInt() == 1
            is String -> {
                val t = value.trim()
                t.equals("true", ignoreCase = true) || t == "1"
            }
            else -> false
        }
    }
}

/**
 * Pure-JVM Pomodoro state machine (no Android framework calls).
 */
object PomodoroLogic {
    const val FOCUS_DURATION_MS = 25L * 60L * 1000L
    const val BREAK_DURATION_MS = 5L * 60L * 1000L
    const val DEFAULT_FOCUS_MIN = 25
    const val DEFAULT_BREAK_MIN = 5

    val FOCUS_OPTIONS_MIN: List<Int> = listOf(5, 10, 15, 20, 25, 30, 35, 40, 45, 50, 55, 60, 75, 90)
    val BREAK_OPTIONS_MIN: List<Int> = listOf(5, 10, 15, 20, 25, 30, 45, 60)

    fun focusDurationMs(state: PomodoroState): Long = state.focusMin.coerceIn(1, 180) * 60_000L

    fun breakDurationMs(state: PomodoroState): Long = state.breakMin.coerceIn(1, 60) * 60_000L

    fun phaseDurationMs(state: PomodoroState, phase: PomodoroPhase = state.phase): Long =
        if (phase == PomodoroPhase.FOCUS) focusDurationMs(state) else breakDurationMs(state)

    fun selectFocusMinutes(state: PomodoroState, minutes: Int, nowMs: Long = 0L): PomodoroState {
        val clamped = minutes.coerceIn(1, 180)
        return if (!state.isSessionActive) {
            state.copy(
                focusMin = clamped,
                phase = PomodoroPhase.FOCUS,
                remainingMs = clamped * 60_000L,
                endAtMs = 0L,
                updatedAtMs = nowMs
            )
        } else {
            state.copy(focusMin = clamped, updatedAtMs = nowMs)
        }
    }

    fun selectBreakMinutes(state: PomodoroState, minutes: Int, nowMs: Long = 0L): PomodoroState {
        val clamped = minutes.coerceIn(1, 60)
        return state.copy(breakMin = clamped, updatedAtMs = nowMs)
    }

    fun startFocus(state: PomodoroState, nowMs: Long): PomodoroState {
        val dur = focusDurationMs(state)
        return state.copy(
            phase = PomodoroPhase.FOCUS,
            running = true,
            paused = false,
            endAtMs = nowMs + dur,
            remainingMs = dur,
            updatedAtMs = nowMs
        )
    }

    fun resolveWithEvent(state: PomodoroState, nowMs: Long): PomodoroResolution {
        if (!state.running) return PomodoroResolution(state, PomodoroFinishEvent.NONE)
        if (nowMs >= state.endAtMs) {
            if (state.phase == PomodoroPhase.FOCUS) {
                val breakDur = breakDurationMs(state)
                val breakEnd = state.endAtMs + breakDur
                return if (nowMs < breakEnd) {
                    PomodoroResolution(
                        state.copy(
                            phase = PomodoroPhase.BREAK,
                            running = true,
                            paused = false,
                            endAtMs = breakEnd,
                            remainingMs = (breakEnd - nowMs).coerceAtLeast(1000L),
                            updatedAtMs = nowMs
                        ),
                        PomodoroFinishEvent.FOCUS_TO_BREAK
                    )
                } else {
                    PomodoroResolution(
                        state.copy(
                            phase = PomodoroPhase.FOCUS,
                            running = false,
                            paused = false,
                            endAtMs = 0L,
                            remainingMs = focusDurationMs(state),
                            updatedAtMs = nowMs
                        ),
                        PomodoroFinishEvent.BREAK_COMPLETED
                    )
                }
            }
            return PomodoroResolution(
                state.copy(
                    phase = PomodoroPhase.FOCUS,
                    running = false,
                    paused = false,
                    endAtMs = 0L,
                    remainingMs = focusDurationMs(state),
                    updatedAtMs = nowMs
                ),
                PomodoroFinishEvent.BREAK_COMPLETED
            )
        }
        val rem = (state.endAtMs - nowMs).coerceAtLeast(0L)
        return PomodoroResolution(
            if (rem == state.remainingMs) state else state.copy(remainingMs = rem),
            PomodoroFinishEvent.NONE
        )
    }

    fun resolveCurrent(state: PomodoroState, nowMs: Long): PomodoroState =
        resolveWithEvent(state, nowMs).state

    fun toggleStartPause(state: PomodoroState, nowMs: Long): PomodoroState {
        val cur = resolveCurrent(state, nowMs)
        return when {
            cur.running -> cur.copy(
                running = false,
                paused = true,
                endAtMs = 0L,
                remainingMs = cur.remainingMs.coerceAtLeast(1000L),
                updatedAtMs = nowMs
            )
            cur.paused -> {
                val dur = cur.remainingMs.coerceAtLeast(1000L)
                cur.copy(
                    running = true,
                    paused = false,
                    endAtMs = nowMs + dur,
                    remainingMs = dur,
                    updatedAtMs = nowMs
                )
            }
            else -> startFocus(cur, nowMs)
        }
    }

    fun reset(state: PomodoroState, nowMs: Long = 0L): PomodoroState =
        state.copy(
            phase = PomodoroPhase.FOCUS,
            running = false,
            paused = false,
            endAtMs = 0L,
            remainingMs = focusDurationMs(state),
            updatedAtMs = nowMs
        )

    fun switchPhase(state: PomodoroState, nowMs: Long = 0L): PomodoroState {
        val nextPhase = oppositePhase(state.phase)
        return state.copy(
            phase = nextPhase,
            running = false,
            paused = false,
            endAtMs = 0L,
            remainingMs = phaseDurationMs(state, nextPhase),
            updatedAtMs = nowMs
        )
    }

    fun formatClock(remainingMs: Long): String {
        val safeMs = remainingMs.coerceAtLeast(0L)
        val totalSeconds = (safeMs + 999L) / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
    }

    private fun oppositePhase(phase: PomodoroPhase): PomodoroPhase =
        if (phase == PomodoroPhase.FOCUS) PomodoroPhase.BREAK else PomodoroPhase.FOCUS
}

/**
 * Pure-JVM Pomodoro sync payload converter supporting both Özay Web
 * `localStorage['timer']` payloads and explicit structured payloads.
 */
object PomodoroSyncParser {
    private val MINUTES_REGEX = Regex("(\\d+)\\s*dk", RegexOption.IGNORE_CASE)

    fun parseTimerSyncPayload(
        rawJson: String?,
        current: PomodoroState,
        nowMs: Long
    ): PomodoroState? {
        val root = parseJsonObjectOrNull(rawJson) ?: return null
        val hasTimerKey = root.has("timer")
        val hasTopLevelTimer = root.has("running") && (
            root.has("phase") ||
                root.has("endTime") ||
                root.has("endAtMs") ||
                root.has("remainingMs")
            )
        if (!hasTimerKey && !hasTopLevelTimer) return null

        val timerObj = if (hasTimerKey) {
            val rawTimer = root.opt("timer")
            when {
                rawTimer == null || rawTimer === JSONObject.NULL ->
                    return PomodoroLogic.reset(current, nowMs)
                rawTimer is JSONObject -> rawTimer
                rawTimer is String -> {
                    val trimmed = rawTimer.trim()
                    if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) {
                        return PomodoroLogic.reset(current, nowMs)
                    }
                    parseJsonObjectOrNull(trimmed) ?: return null
                }
                else -> return null
            }
        } else {
            root
        }

        val label = timerObj.optStringClean("label")
        val explicitPhase = timerObj.optStringClean("phase").lowercase(Locale.ROOT)
        val phase = when (explicitPhase) {
            "break", "mola" -> PomodoroPhase.BREAK
            "focus", "odak", "ders" -> PomodoroPhase.FOCUS
            else -> if (
                label.contains("mola", ignoreCase = true) ||
                label.contains("break", ignoreCase = true)
            ) {
                PomodoroPhase.BREAK
            } else {
                PomodoroPhase.FOCUS
            }
        }

        val totalMs = timerObj.optLongOrNull("total") ?: 0L
        val nextObj = if (timerObj.has("next") && !timerObj.isNull("next")) {
            when (val rawNext = timerObj.opt("next")) {
                is JSONObject -> rawNext
                is String -> parseJsonObjectOrNull(rawNext)
                else -> null
            }
        } else {
            null
        }

        val explicitFocusMin = timerObj.optIntOrNull("focusMin")?.takeIf { it > 0 }
        val focusMin = (
            explicitFocusMin
                ?: if (phase == PomodoroPhase.FOCUS) {
                    msToMinutesRounded(totalMs) ?: parseMinutesFromLabel(label)
                } else {
                    null
                }
                ?: current.focusMin
            ).coerceIn(1, 180)

        val explicitBreakMin = timerObj.optIntOrNull("breakMin")?.takeIf { it > 0 }
        val nextMs = nextObj?.optLongOrNull("ms") ?: 0L
        val nextLabel = nextObj?.optStringClean("label").orEmpty()
        val breakMin = (
            explicitBreakMin
                ?: if (phase == PomodoroPhase.BREAK) {
                    msToMinutesRounded(totalMs) ?: parseMinutesFromLabel(label)
                } else {
                    msToMinutesRounded(nextMs) ?: parseMinutesFromLabel(nextLabel)
                }
                ?: current.breakMin
            ).coerceIn(1, 60)

        val phaseDur = if (phase == PomodoroPhase.FOCUS) focusMin * 60_000L else breakMin * 60_000L
        val rawEnd = timerObj.optLongOrNull("endTime")
            ?: timerObj.optLongOrNull("endAtMs")
            ?: timerObj.optLongOrNull("end")
            ?: 0L

        var paused = timerObj.optBooleanOrNull("paused") ?: false
        val running = timerObj.optBooleanOrNull("running") ?: (!paused && rawEnd > nowMs)
        if (running) {
            paused = false
        }

        val explicitRemainingMs = timerObj.optLongOrNull("remainingMs")
        val explicitRemMs = timerObj.optLongOrNull("rem")
        val hasExplicitRemainingOrRem = explicitRemainingMs != null || explicitRemMs != null
        var remainingMs = when {
            explicitRemainingMs != null -> explicitRemainingMs.coerceAtLeast(0L)
            paused -> (explicitRemMs ?: if (rawEnd > nowMs) rawEnd - nowMs else phaseDur).coerceAtLeast(0L)
            else -> (rawEnd - nowMs).coerceAtLeast(0L)
        }

        if (!running && !paused) {
            if (hasExplicitRemainingOrRem) {
                if (remainingMs <= 0L) {
                    return PomodoroLogic.reset(
                        current.copy(focusMin = focusMin, breakMin = breakMin),
                        nowMs
                    )
                } else if (remainingMs < phaseDur) {
                    paused = true
                }
            } else if (rawEnd in 1..nowMs) {
                return PomodoroLogic.reset(
                    current.copy(focusMin = focusMin, breakMin = breakMin),
                    nowMs
                )
            } else if (rawEnd <= 0L) {
                remainingMs = phaseDur
            }
        }

        val endAtMs = if (running) {
            if (rawEnd > nowMs) rawEnd else nowMs + remainingMs.coerceAtLeast(1000L)
        } else {
            0L
        }

        val parsed = PomodoroState(
            phase = phase,
            running = running,
            paused = paused,
            endAtMs = endAtMs,
            remainingMs = remainingMs,
            focusMin = focusMin,
            breakMin = breakMin,
            updatedAtMs = nowMs
        )
        return PomodoroLogic.resolveCurrent(parsed, nowMs)
    }

    fun toWebTimerJson(state: PomodoroState, nowMs: Long): String? {
        if (!state.isSessionActive) return null
        val cur = PomodoroLogic.resolveCurrent(state, nowMs)
        if (!cur.isSessionActive) return null

        val focusMin = cur.focusMin.coerceIn(1, 180)
        val breakMin = cur.breakMin.coerceIn(1, 60)
        val total = PomodoroLogic.phaseDurationMs(cur)
        val rem = if (cur.running) {
            (cur.endAtMs - nowMs).coerceAtLeast(1000L)
        } else {
            cur.remainingMs.coerceAtLeast(1000L)
        }
        val end = if (cur.running) cur.endAtMs else nowMs + rem
        val label = if (cur.phase == PomodoroPhase.FOCUS) {
            "Ders ($focusMin dk)"
        } else {
            "Mola ($breakMin dk)"
        }
        val next: Any = if (cur.phase == PomodoroPhase.FOCUS) {
            JSONObject()
                .put("ms", PomodoroLogic.breakDurationMs(cur))
                .put("label", "Mola ($breakMin dk)")
        } else {
            JSONObject.NULL
        }
        return JSONObject()
            .put("total", total)
            .put("rem", rem)
            .put("end", end)
            .put("label", label)
            .put("next", next)
            .put("paused", !cur.running)
            .toString()
    }

    private fun parseMinutesFromLabel(label: String): Int? =
        MINUTES_REGEX.find(label)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }

    private fun msToMinutesRounded(ms: Long): Int? {
        if (ms <= 0L) return null
        return ((ms + 30_000L) / 60_000L).toInt().coerceAtLeast(1)
    }

    private fun parseJsonObjectOrNull(rawJson: String?): JSONObject? {
        val trimmed = rawJson?.trim().orEmpty()
        if (trimmed.isEmpty() || !trimmed.startsWith('{')) return null
        return try {
            JSONObject(trimmed)
        } catch (_: Exception) {
            null
        }
    }

    private fun JSONObject.optLongOrNull(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        val raw = opt(key) ?: return null
        return when (raw) {
            is Number -> raw.toLong()
            is String -> raw.trim().toDoubleOrNull()?.toLong()
            else -> null
        }
    }

    private fun JSONObject.optIntOrNull(key: String): Int? = optLongOrNull(key)?.toInt()

    private fun JSONObject.optStringClean(key: String): String {
        if (!has(key) || isNull(key)) return ""
        val raw = opt(key) ?: return ""
        return if (raw is JSONObject || raw is JSONArray) "" else raw.toString().trim()
    }

    private fun JSONObject.optBooleanOrNull(key: String): Boolean? {
        if (!has(key) || isNull(key)) return null
        return when (val raw = opt(key)) {
            is Boolean -> raw
            is String -> when (raw.trim().lowercase(Locale.ROOT)) {
                "true" -> true
                "false" -> false
                else -> null
            }
            else -> null
        }
    }
}

object PomodoroStore {
    private const val PREF = "ozay_skydive_prefs"
    private const val KEY_PHASE = "pomo_phase"
    private const val KEY_RUNNING = "pomo_running"
    private const val KEY_PAUSED = "pomo_paused"
    private const val KEY_END_AT_MS = "pomo_end_at_ms"
    private const val KEY_REMAINING_MS = "pomo_remaining_ms"
    private const val KEY_FOCUS_MIN = "pomo_focus_min"
    private const val KEY_BREAK_MIN = "pomo_break_min"
    private const val KEY_UPDATED_AT_MS = "pomo_updated_at_ms"
    private const val KEY_DIRTY_FOR_WEB = "pomo_dirty_for_web"

    private fun prefs(ctx: Context) =
        (ctx.applicationContext ?: ctx).getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun load(ctx: Context): PomodoroState {
        val sp = prefs(ctx)
        val phaseName = sp.getString(KEY_PHASE, PomodoroPhase.FOCUS.name).orEmpty()
        val phase = if (phaseName == PomodoroPhase.BREAK.name) {
            PomodoroPhase.BREAK
        } else {
            PomodoroPhase.FOCUS
        }
        val focusMin = sp.getInt(KEY_FOCUS_MIN, PomodoroLogic.DEFAULT_FOCUS_MIN).coerceIn(1, 180)
        val breakMin = sp.getInt(KEY_BREAK_MIN, PomodoroLogic.DEFAULT_BREAK_MIN).coerceIn(1, 60)
        val defaultMs = (if (phase == PomodoroPhase.FOCUS) focusMin else breakMin) * 60_000L
        return PomodoroState(
            phase = phase,
            running = sp.getBoolean(KEY_RUNNING, false),
            paused = sp.getBoolean(KEY_PAUSED, false),
            endAtMs = sp.getLong(KEY_END_AT_MS, 0L),
            remainingMs = sp.getLong(KEY_REMAINING_MS, defaultMs),
            focusMin = focusMin,
            breakMin = breakMin,
            updatedAtMs = sp.getLong(KEY_UPDATED_AT_MS, 0L)
        )
    }

    fun save(ctx: Context, state: PomodoroState, markDirtyForWeb: Boolean = false) {
        val editor = prefs(ctx).edit()
            .putString(KEY_PHASE, state.phase.name)
            .putBoolean(KEY_RUNNING, state.running)
            .putBoolean(KEY_PAUSED, state.paused)
            .putLong(KEY_END_AT_MS, state.endAtMs)
            .putLong(KEY_REMAINING_MS, state.remainingMs)
            .putInt(KEY_FOCUS_MIN, state.focusMin.coerceIn(1, 180))
            .putInt(KEY_BREAK_MIN, state.breakMin.coerceIn(1, 60))
            .putLong(KEY_UPDATED_AT_MS, state.updatedAtMs)
        if (markDirtyForWeb) {
            editor.putBoolean(KEY_DIRTY_FOR_WEB, true)
        }
        editor.apply()
    }

    fun isDirtyForWeb(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_DIRTY_FOR_WEB, false)

    fun clearDirtyForWeb(ctx: Context) {
        prefs(ctx).edit().putBoolean(KEY_DIRTY_FOR_WEB, false).apply()
    }
}

object OzayWidgetBroadcaster {
    private val PROVIDER_CLASSES = listOf(
        OzayWidgetProvider::class.java,
        ScheduleWidgetProvider::class.java,
        TasksWidgetProvider::class.java,
        PomodoroWidgetProvider::class.java,
        MusicWidgetProvider::class.java,
        NoteWidgetProvider::class.java,
        MiniVoiceWidgetProvider::class.java
    )

    fun broadcastUpdateAll(context: Context) {
        val appContext = context.applicationContext ?: context
        val manager = try {
            AppWidgetManager.getInstance(appContext)
        } catch (_: Exception) {
            return
        } ?: return

        for (cls in PROVIDER_CLASSES) {
            try {
                val component = ComponentName(appContext, cls)
                val ids = manager.getAppWidgetIds(component)
                if (ids != null && ids.isNotEmpty()) {
                    val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).apply {
                        this.component = component
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                    }
                    appContext.sendBroadcast(intent)
                }
            } catch (_: Exception) {
                // Ignore per-provider failures so remaining widgets still update.
            }
        }
    }
}
