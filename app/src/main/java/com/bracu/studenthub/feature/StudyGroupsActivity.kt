package com.bracu.studenthub.feature

import android.content.Context
import android.content.Intent
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Study groups for the courses the student is enrolled in. Contact details and member names are only
 * shown to people who joined. Groups disappear after their meeting day. Admins see all groups and can remove them.
 */
class StudyGroupsActivity : ListScreenActivity() {
    override val screenTitle = "Study Groups"
    override val searchHint: String? = "Search by course or topic"
    override val emptyText = "No study groups yet for your courses. Start one!"

    private val filterCourse: Int get() = intent.getIntExtra(EXTRA_COURSE, -1)
    private var autoStarted = false

    override suspend fun loadRows(): FOutcome<List<RowItem>> {
        addLabel = if (isAdmin) null else "Start a study group"
        return when (val r = Net.fetch<List<StudyGroup>>(app, "GET", "/study-groups")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> {
                val rows = mutableListOf<RowItem>()
                val today = LocalDate.now()
                var last = ""
                val shown = if (filterCourse >= 0) r.value.filter { it.courseId == filterCourse } else r.value
                shown.forEach { g ->
                    if (g.date != last) {
                        last = g.date
                        val label = ExamLogic.dateLabel(g.date).uppercase()
                        rows += RowItem(if (ExamLogic.parseDate(g.date) == today) "TODAY • $label" else label, header = true)
                    }
                    val status = when {
                        g.mine -> "You started this"
                        g.joined -> "You joined"
                        g.members >= g.maxMembers -> "Full"
                        else -> "Tap to join"
                    }
                    val sb = StringBuilder()
                    sb.append("${ExamLogic.time(g.startMin)} • ${g.place}\n${g.members}/${g.maxMembers} joined • $status")
                    if (g.contact != null) sb.append("\nContact: ${g.contact}")
                    if (g.memberNames.isNotEmpty()) sb.append("\nMembers: ${g.memberNames.joinToString(", ")}")
                    rows += RowItem(
                        title = "${g.courseCode}: ${g.title}",
                        subtitle = sb.toString(),
                        searchText = "${g.courseCode} ${g.title} ${g.place}",
                        onClick = { act(g) },
                    )
                }
                if (!autoStarted && intent.getBooleanExtra(EXTRA_START, false) && !isAdmin) {
                    autoStarted = true
                    binding_post { onAddClicked() }
                }
                FOutcome.Ok(rows)
            }
        }
    }

    private fun binding_post(action: () -> Unit) {
        window.decorView.post(action)
    }

    private fun act(g: StudyGroup) {
        when {
            isAdmin -> chooseOne("${g.courseCode} group", listOf("Remove this group")) { remove(g) }
            g.mine -> chooseOne("Your group", listOf("Delete this group")) { remove(g) }
            g.joined -> chooseOne("${g.courseCode} group", listOf("Leave this group")) {
                request(
                    { Net.fetch<FeatureOk>(app, "POST", "/study-groups/${g.id}/leave") },
                    onOk = {
                        toast("You left the group")
                        reload()
                    },
                )
            }
            g.members >= g.maxMembers -> toast("This group is full")
            else -> confirmAction(
                "Join this group?",
                "${g.title}\n${ExamLogic.dateLabel(g.date)}, ${ExamLogic.time(g.startMin)}\n${g.place}\n\nMembers will see your name, and you will see the contact details.",
                "Join",
            ) {
                request(
                    { Net.fetch<FeatureOk>(app, "POST", "/study-groups/${g.id}/join") },
                    onOk = {
                        toast("Joined! Contact details are now visible.")
                        reload()
                    },
                )
            }
        }
    }

    private fun remove(g: StudyGroup) {
        confirmAction("Delete group", "Delete \"${g.title}\" for everyone?", "Delete") {
            request(
                { Net.fetch<FeatureOk>(app, "DELETE", "/study-groups/${g.id}") },
                onOk = {
                    toast("Group deleted")
                    reload()
                },
            )
        }
    }

    override fun onAddClicked() {
        request({ Net.fetch<List<EnrolledCourse>>(app, "GET", "/me/courses") }, onOk = { courses ->
            if (courses.isEmpty()) {
                toast("Pick your courses first (My Courses)")
                return@request
            }
            val courseLabels = courses.associate { "${it.code} - ${it.name}" to it.id }
            val defaultCourse = courses.firstOrNull { it.id == filterCourse }?.let { "${it.code} - ${it.name}" } ?: courseLabels.keys.first()
            val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
            val dateLabels = (0..20).associate { LocalDate.now().plusDays(it.toLong()).format(dayFormat) to LocalDate.now().plusDays(it.toLong()).toString() }
            val timeLabels = (8 * 2..21 * 2).associate { ExamLogic.time((it / 2) * 60 + (it % 2) * 30) to (it / 2) * 60 + (it % 2) * 30 }
            val sizes = (3..10).map { it.toString() }
            showForm(
                title = "Start a study group",
                fields = listOf(
                    FormField("course", "Course", defaultCourse, choices = courseLabels.keys.toList()),
                    FormField("title", "What is it for? (e.g. CSE 220 midterm revision)", multiline = true),
                    FormField("date", "Day", dateLabels.keys.first(), choices = dateLabels.keys.toList()),
                    FormField("time", "Time", timeLabels.keys.first { it.startsWith("4:00 PM") }, choices = timeLabels.keys.toList()),
                    FormField("place", "Where? (e.g. Library 2nd floor)"),
                    FormField("size", "Maximum members", "6", choices = sizes),
                    FormField("contact", "How can members reach you? (phone / WhatsApp / Messenger)"),
                ),
                positive = "Start",
            ) { v, close ->
                val body = StudyGroupInput(
                    courseId = courseLabels[v["course"]] ?: -1,
                    title = v["title"].orEmpty(),
                    date = dateLabels[v["date"]].orEmpty(),
                    startMin = timeLabels[v["time"]] ?: 0,
                    place = v["place"].orEmpty(),
                    maxMembers = v["size"]?.toIntOrNull() ?: 6,
                    contact = v["contact"].orEmpty(),
                )
                request(
                    { Net.fetch<FeatureOk>(app, "POST", "/study-groups", Net.encode(body)) },
                    onOk = {
                        close(true)
                        toast("Study group started")
                        reload()
                    },
                    onFail = {
                        toast(it)
                        close(false)
                    },
                )
            }
        })
    }

    companion object {
        private const val EXTRA_COURSE = "course_id"
        private const val EXTRA_START = "start_form"

        fun open(context: Context, courseId: Int, startForm: Boolean) {
            context.startActivity(
                Intent(context, StudyGroupsActivity::class.java)
                    .putExtra(EXTRA_COURSE, courseId)
                    .putExtra(EXTRA_START, startForm),
            )
        }
    }
}
