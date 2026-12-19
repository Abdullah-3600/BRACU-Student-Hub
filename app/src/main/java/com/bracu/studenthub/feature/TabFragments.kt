package com.bracu.studenthub.feature

import android.content.Intent
import android.net.Uri
import androidx.navigation.fragment.findNavController
import com.bracu.studenthub.R
import com.bracu.studenthub.data.ResourceDto
import com.bracu.studenthub.openLink
import android.view.View
import android.widget.ArrayAdapter
import java.time.LocalDate

/** Bottom-bar tab: faculty list with ratings; tap a name to read and write reviews. */
class FacultyTabFragment : ListScreenFragment() {
    override val screenTitle = "Faculty Reviews"
    override val searchHint: String? = "Search faculty"
    override val emptyText = "No faculty have been added yet."

    override suspend fun loadRows(): FOutcome<List<RowItem>> =
        when (val r = Net.fetch<List<FacultyCard>>(app, "GET", "/faculty")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> FOutcome.Ok(
                r.value.map { f ->
                    RowItem(
                        title = f.name,
                        subtitle = facultySubtitle(f),
                        searchText = "${f.name} ${f.abbreviation.orEmpty()} ${f.department.orEmpty()}",
                        onClick = { FacultyDetailActivity.open(requireContext(), f.id, f.name) },
                    )
                },
            )
        }
}

private fun typeLabel(type: String) = when (type) {
    "lecture_slide" -> "Lecture slide"
    "lab_material" -> "Lab material"
    "past_question" -> "Past question"
    else -> "Resource"
}

/**
 * Bottom-bar tab: pick one of your courses and see everything for it in one place:
 * resources, your upcoming exam, and study groups (with an option to start one).
 */
class CoursesFragment : ListScreenFragment() {
    override val screenTitle = "Courses"
    override val emptyText = "Nothing to show."

    private var courses: List<EnrolledCourse> = emptyList()
    private var selectedId = -1

    override fun onViewReady() {
        b.courseDropdown.setOnItemClickListener { _, _, position, _ ->
            courses.getOrNull(position)?.let {
                selectedId = it.id
                reload()
            }
        }
    }

    override suspend fun loadRows(): FOutcome<List<RowItem>> {
        val mine = when (val r = Net.fetch<List<EnrolledCourse>>(app, "GET", "/me/courses")) {
            is FOutcome.Fail -> return r
            is FOutcome.Ok -> r.value
        }
        courses = mine
        if (mine.isEmpty()) {
            b.courseLayout.visibility = View.GONE
            return FOutcome.Ok(
                listOf(
                    RowItem(
                        title = "You haven't picked any courses yet",
                        subtitle = "Tap here to choose your courses for this semester.",
                        onClick = { findNavController().navigate(R.id.myCoursesFragment) },
                    ),
                ),
            )
        }
        if (mine.none { it.id == selectedId }) selectedId = mine.first().id
        val course = mine.first { it.id == selectedId }
        b.courseLayout.visibility = View.VISIBLE
        b.courseDropdown.setAdapter(ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, mine.map { "${it.code} - ${it.name}" }))
        b.courseDropdown.setText("${course.code} - ${course.name}", false)

        val resources = when (val r = Net.fetch<List<ResourceDto>>(app, "GET", "/resources?courseId=${course.id}")) {
            is FOutcome.Fail -> return r
            is FOutcome.Ok -> r.value
        }
        // Exams and study groups are optional extras: if they fail to load the course page still works.
        val exams = (Net.fetch<List<ExamSlot>>(app, "GET", "/me/exams") as? FOutcome.Ok)?.value.orEmpty()
        val groups = (Net.fetch<List<StudyGroup>>(app, "GET", "/study-groups") as? FOutcome.Ok)?.value.orEmpty()

        val ctx = requireContext()
        val rows = mutableListOf<RowItem>()

        rows += RowItem("RESOURCES", header = true)
        if (resources.isEmpty()) {
            rows += RowItem("No resources published for this course yet")
        }
        resources.forEach { r ->
            val host = Uri.parse(r.url).host?.removePrefix("www.").orEmpty()
            val rating = r.avgRating?.let { "★ ${"%.1f".format(it)} (${r.ratingCount})" } ?: "not rated yet"
            rows += RowItem(
                title = r.title,
                subtitle = "${typeLabel(r.type)} • $host • $rating\nTap to open • hold to rate or report",
                onClick = { ctx.openLink(r.url) },
                onLongClick = { showResourceOptions(ctx, r.id, r.title, r.myRating) { reload() } },
            )
        }
        rows += RowItem(
            title = "Can't find something? Request material",
            subtitle = "Ask for notes or past questions for ${course.code}",
            onClick = { startActivity(Intent(ctx, RequestsActivity::class.java)) },
        )

        rows += RowItem("UPCOMING EXAMS", header = true)
        val examView = ExamLogic.build(ctx, exams.filter { it.courseId == course.id })
        val today = LocalDate.now()
        val upcoming = examView.visible.filter { e -> ExamLogic.parseDate(e.date)?.let { !it.isBefore(today) } ?: false }
        upcoming.forEach { e ->
            rows += RowItem(
                title = "${ExamLogic.kindLabel(e.kind)} • ${ExamLogic.dateLabel(e.date)}",
                subtitle = "${ExamLogic.time(e.startMin)} - ${ExamLogic.time(e.endMin)} • Room ${e.room}" +
                    (if (e.section.isNotBlank()) " • Sec ${e.section}" else ""),
            )
        }
        if (examView.needsPick.isNotEmpty()) {
            val sections = examView.multiSection.getValue(course.id).second
            rows += RowItem(
                title = "Choose your section to see your exam",
                subtitle = "${sections.size} sections: tap to pick yours",
                onClick = {
                    ctx.chooseOne("${course.code} section", sections.map { "Section $it" }) { which ->
                        SectionPrefs.set(ctx, course.id, sections[which])
                        reload()
                    }
                },
            )
        } else if (upcoming.isEmpty()) {
            rows += RowItem("No exam scheduled yet")
        }

        rows += RowItem("STUDY GROUPS", header = true)
        val forCourse = groups.filter { it.courseId == course.id }
        forCourse.forEach { g ->
            val status = when {
                g.mine -> "you started this"
                g.joined -> "you joined"
                g.members >= g.maxMembers -> "full"
                else -> "open"
            }
            rows += RowItem(
                title = "${ExamLogic.dateLabel(g.date)}, ${ExamLogic.time(g.startMin)}: ${g.title}",
                subtitle = "${g.place} • ${g.members}/${g.maxMembers} • $status",
                onClick = { StudyGroupsActivity.open(ctx, course.id, startForm = false) },
            )
        }
        rows += RowItem(
            title = if (forCourse.isEmpty()) "No study groups yet: start one" else "Start a new study group",
            subtitle = "Ask classmates in ${course.code} to join you",
            onClick = { StudyGroupsActivity.open(ctx, course.id, startForm = true) },
        )
        return FOutcome.Ok(rows)
    }
}
