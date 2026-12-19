package com.bracu.studenthub.feature

import android.content.Context
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

class RoutineView(
    val visible: List<ClassSlot>,
    /** courseId -> (course code, sections) for courses that have several sections */
    val multiSection: Map<Int, Pair<String, List<String>>>,
    /** subset of multiSection where the student has not picked a section yet */
    val needsPick: Set<Int>,
)

object RoutineLogic {
    /** Saturday first: the BRACU week runs Sat..Thu. */
    val dayOrder = listOf(6, 7, 1, 2, 3, 4, 5)
    val dayNames = mapOf(1 to "Monday", 2 to "Tuesday", 3 to "Wednesday", 4 to "Thursday", 5 to "Friday", 6 to "Saturday", 7 to "Sunday")

    private val sectionOrder = compareBy<String>({ Regex("^\\d+").find(it)?.value?.toIntOrNull() ?: Int.MAX_VALUE }, { it })

    fun build(context: Context, all: List<ClassSlot>): RoutineView {
        val visible = mutableListOf<ClassSlot>()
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
        return RoutineView(visible.sortedWith(compareBy({ dayOrder.indexOf(it.day) }, { it.startMin })), multi, needs)
    }

    fun today(view: RoutineView, date: LocalDate = LocalDate.now()): List<ClassSlot> =
        view.visible.filter { it.day == date.dayOfWeek.value }.sortedBy { it.startMin }

    fun facultyLabel(s: ClassSlot): String = when {
        s.facultyName.isNotBlank() && s.facultyAbbr.isNotBlank() -> "${s.facultyName} (${s.facultyAbbr})"
        s.facultyName.isNotBlank() -> s.facultyName
        s.facultyAbbr.isNotBlank() -> s.facultyAbbr
        else -> ""
    }

    /** "in 40 min" / "now" / "finished" for one of today's classes. */
    fun statusOf(s: ClassSlot, now: LocalDateTime = LocalDateTime.now()): String {
        val start = now.toLocalDate().atTime(LocalTime.of(s.startMin / 60, s.startMin % 60))
        val end = now.toLocalDate().atTime(LocalTime.of(s.endMin / 60, s.endMin % 60))
        return when {
            now.isAfter(end) -> "finished"
            now.isAfter(start) -> "happening now"
            else -> {
                val mins = ChronoUnit.MINUTES.between(now, start)
                if (mins < 60) "in $mins min" else "in ${mins / 60}h ${mins % 60}m"
            }
        }
    }
}
