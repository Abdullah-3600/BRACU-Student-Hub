package com.bracu.studenthub.feature

import android.content.Context
import com.bracu.studenthub.StudentHubApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Remembers which section of a multi-section course the student attends. The choice is kept on the phone
 * and also saved on the server, so it follows the account to a new phone (SectionSync).
 */
object SectionPrefs {
    private fun prefs(context: Context) = context.getSharedPreferences("section_prefs", Context.MODE_PRIVATE)
    fun get(context: Context, courseId: Int): String? = prefs(context).getString("section_$courseId", null)

    fun setLocal(context: Context, courseId: Int, section: String) {
        prefs(context).edit().putString("section_$courseId", section).apply()
    }

    fun set(context: Context, courseId: Int, section: String) {
        setLocal(context, courseId, section)
        SectionSync.push(context, courseId, section)
    }

    fun allLocal(context: Context): Map<Int, String> =
        prefs(context).all.mapNotNull { (k, v) ->
            if (k.startsWith("section_") && v is String) k.removePrefix("section_").toIntOrNull()?.let { it to v } else null
        }.toMap()
}

object SectionSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun push(context: Context, courseId: Int, section: String) {
        val app = context.applicationContext as? StudentHubApp ?: return
        scope.launch {
            Net.fetch<FeatureOk>(app, "PUT", "/me/courses/$courseId/section", Net.encode(SectionInput(section)))
        }
    }

    /** Server wins for courses it knows; choices made before the sync existed are uploaded once. */
    suspend fun pull(context: Context) {
        val app = context.applicationContext as? StudentHubApp ?: return
        val r = Net.fetch<List<SectionChoice>>(app, "GET", "/me/sections")
        if (r !is FOutcome.Ok) return
        val remote = r.value.associate { it.courseId to it.section }
        remote.forEach { (id, section) -> SectionPrefs.setLocal(context, id, section) }
        SectionPrefs.allLocal(context).filter { it.key !in remote }.forEach { (id, section) -> push(context, id, section) }
    }
}

class ExamView(
    val visible: List<ExamSlot>,
    /** courseId -> (course code, sections) for courses that have several sections */
    val multiSection: Map<Int, Pair<String, List<String>>>,
    /** subset of multiSection where the student has not picked a section yet */
    val needsPick: Set<Int>,
)

object ExamLogic {
    private val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)

    fun kindLabel(kind: String) = if (kind == "final") "Final" else "Mid-Term"

    fun time(min: Int): String {
        val h = min / 60
        val m = min % 60
        val ap = if (h >= 12) "PM" else "AM"
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "%d:%02d %s".format(h12, m, ap)
    }

    fun parseDate(iso: String): LocalDate? = try { LocalDate.parse(iso) } catch (e: Exception) { null }

    fun dateLabel(iso: String): String = parseDate(iso)?.format(dayFormat) ?: iso

    /** Sections sort by their leading number first ("2" before "10"), then by text. */
    private val sectionOrder = compareBy<String>({ Regex("^\\d+").find(it)?.value?.toIntOrNull() ?: Int.MAX_VALUE }, { it })

    fun build(context: Context, all: List<ExamSlot>): ExamView {
        val visible = mutableListOf<ExamSlot>()
        val multi = linkedMapOf<Int, Pair<String, List<String>>>()
        val needs = linkedSetOf<Int>()
        all.groupBy { it.courseId }.forEach { (courseId, slots) ->
            val sections = slots.map { it.section }.distinct().sortedWith(sectionOrder)
            if (sections.size <= 1) {
                visible.addAll(slots)
            } else {
                multi[courseId] = slots.first().courseCode to sections
                val chosen = SectionPrefs.get(context, courseId)
                if (chosen != null && chosen in sections) {
                    visible.addAll(slots.filter { it.section == chosen })
                } else {
                    needs.add(courseId)
                }
            }
        }
        return ExamView(visible.sortedWith(compareBy({ it.date }, { it.startMin })), multi, needs)
    }

    fun startOf(e: ExamSlot): LocalDateTime? =
        parseDate(e.date)?.atTime(LocalTime.of(e.startMin / 60, e.startMin % 60))

    fun nextExamText(view: ExamView, now: LocalDateTime = LocalDateTime.now()): String {
        if (view.visible.isEmpty() && view.needsPick.isEmpty()) return "No exams scheduled for your courses yet"
        val upcoming = view.visible.mapNotNull { e -> startOf(e)?.let { it to e } }
            .filter { it.first.isAfter(now.minusHours(2)) }
            .minByOrNull { it.first }
        if (upcoming == null) {
            return if (view.needsPick.isNotEmpty()) "Choose your sections to see your exams" else "No upcoming exams"
        }
        val (start, e) = upcoming
        val whenText = when {
            start.toLocalDate() == now.toLocalDate() -> "today ${time(e.startMin)}"
            start.toLocalDate() == now.toLocalDate().plusDays(1) -> "tomorrow ${time(e.startMin)}"
            else -> "${start.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))}, ${time(e.startMin)}"
        }
        val more = if (view.needsPick.isNotEmpty()) " (pick sections for more)" else ""
        return "Next: ${e.courseCode} $whenText, room ${e.room}$more"
    }
}
