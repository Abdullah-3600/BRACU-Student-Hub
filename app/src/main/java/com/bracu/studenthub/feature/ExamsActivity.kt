package com.bracu.studenthub.feature

import java.time.LocalDate

/** Exam schedule (mid-term and final) of the courses the student is enrolled in, with rooms and times. */
class ExamsActivity : ListScreenActivity() {
    override val screenTitle = "My Exam Schedule"
    override val emptyText = "No exams found yet. Pick your courses, and wait for the admin to publish the exam schedule."

    private var multi: Map<Int, Pair<String, List<String>>> = emptyMap()

    override suspend fun loadRows(): FOutcome<List<RowItem>> =
        when (val r = Net.fetch<List<ExamSlot>>(app, "GET", "/me/exams")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> {
                val view = ExamLogic.build(this, r.value)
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
                val today = LocalDate.now()
                var lastDate = ""
                view.visible.forEach { e ->
                    if (e.date != lastDate) {
                        lastDate = e.date
                        val d = ExamLogic.parseDate(e.date)
                        val label = ExamLogic.dateLabel(e.date).uppercase()
                        rows += RowItem(if (d == today) "TODAY • $label" else label, header = true)
                    }
                    rows += RowItem(
                        title = "${e.courseCode} • ${ExamLogic.kindLabel(e.kind)}" +
                            (if (e.section.isNotBlank()) " • Sec ${e.section}" else ""),
                        subtitle = "${ExamLogic.time(e.startMin)} - ${ExamLogic.time(e.endMin)} • Room ${e.room}",
                    )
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
