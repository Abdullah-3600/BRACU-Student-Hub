package com.bracu.studenthub.feature

import java.time.LocalDate

/** Weekly class routine of the student's courses and sections, with room and faculty. Tap a class for the faculty's reviews. */
class RoutineActivity : ListScreenActivity() {
    override val screenTitle = "My Class Routine"
    override val emptyText = "No classes found yet. Pick your courses, and wait for the admin to publish the routine."

    private var multi: Map<Int, Pair<String, List<String>>> = emptyMap()

    override suspend fun loadRows(): FOutcome<List<RowItem>> =
        when (val r = Net.fetch<List<ClassSlot>>(app, "GET", "/me/routine")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> {
                val view = RoutineLogic.build(this, r.value)
                multi = view.multiSection
                addLabel = if (multi.isEmpty()) null else "Change my section"
                val rows = mutableListOf<RowItem>()
                if (view.needsPick.isNotEmpty()) {
                    rows += RowItem("CHOOSE YOUR SECTION", header = true)
                    view.needsPick.forEach { id ->
                        val (code, sections) = multi.getValue(id)
                        rows += RowItem(
                            title = "Which section of $code are you in?",
                            subtitle = "Tap to choose (${sections.size} sections)",
                            onClick = { pickSection(id) },
                        )
                    }
                }
                val today = LocalDate.now().dayOfWeek.value
                RoutineLogic.dayOrder.forEach { day ->
                    val slots = view.visible.filter { it.day == day }
                    if (slots.isNotEmpty()) {
                        val name = RoutineLogic.dayNames.getValue(day).uppercase()
                        rows += RowItem(if (day == today) "TODAY • $name" else name, header = true)
                        slots.forEach { s ->
                            val faculty = RoutineLogic.facultyLabel(s)
                            rows += RowItem(
                                title = "${ExamLogic.time(s.startMin)} - ${ExamLogic.time(s.endMin)} • ${s.courseCode}" +
                                    (if (s.section.isNotBlank()) " (Sec ${s.section})" else ""),
                                subtitle = "Room ${s.room}" + (if (faculty.isNotBlank()) "\n$faculty" else ""),
                                onClick = s.facultyId?.let { id ->
                                    { FacultyDetailActivity.open(this, id, s.facultyName.ifBlank { s.facultyAbbr }) }
                                },
                            )
                        }
                    }
                }
                FOutcome.Ok(rows)
            }
        }

    override fun onAddClicked() {
        val ids = multi.keys.toList()
        chooseOne("Change section for", ids.map { multi.getValue(it).first }) { which -> pickSection(ids[which]) }
    }

    private fun pickSection(courseId: Int) {
        val (code, sections) = multi[courseId] ?: return
        chooseOne("$code section", sections.map { "Section $it" }) { which ->
            SectionPrefs.set(this, courseId, sections[which])
            reload()
        }
    }
}
