package com.bracu.studenthub.feature

import android.content.Intent
import com.google.android.material.dialog.MaterialAlertDialogBuilder

private val RESOURCE_TYPES = listOf("lecture_slide", "lab_material", "past_question", "other")

/** Wireframe screen 6. Admin role only. */
class AdminActivity : ListScreenActivity() {
    override val screenTitle = "Admin Dashboard"

    override suspend fun loadRows(): FOutcome<List<RowItem>> {
        if (!isAdmin) {
            finish()
            return FOutcome.Ok(emptyList())
        }
        fun go(cls: Class<*>) = startActivity(Intent(this, cls))
        return FOutcome.Ok(
            listOf(
                RowItem("Moderate Reviews", "Approve or reject faculty reviews", onClick = { go(AdminReviewsActivity::class.java) }),
                RowItem("Manage Users", "Roles, password resets, remove accounts", onClick = { go(AdminUsersActivity::class.java) }),
                RowItem("Manage Courses", "Add, edit or delete courses", onClick = { go(AdminCoursesActivity::class.java) }),
                RowItem("Publish Resources", "Add, edit or delete resource links", onClick = { go(AdminResourcesActivity::class.java) }),
                RowItem("Notices", "Post and manage notices for students", onClick = { go(NoticesActivity::class.java) }),
                RowItem("Class Routine Upload", "Upload the class routine Excel sheet", onClick = { go(AdminRoutineActivity::class.java) }),
                RowItem("Exam Schedule Upload", "Upload the exam schedule PDF or Excel", onClick = { go(AdminExamActivity::class.java) }),
                RowItem("Material Requests", "What students are asking for", onClick = { go(AdminRequestsActivity::class.java) }),
                RowItem("Reported Links", "Broken or wrong resource links", onClick = { go(AdminReportsActivity::class.java) }),
                RowItem("Manage Semesters", "Add semesters and switch the current one", onClick = { go(AdminSemestersActivity::class.java) }),
                RowItem("Study Groups", "See and remove study groups", onClick = { go(StudyGroupsActivity::class.java) }),
                RowItem("Manage Faculty", "Add or remove faculty members", onClick = { go(AdminFacultyActivity::class.java) }),
            ),
        )
    }
}

class AdminReviewsActivity : ListScreenActivity() {
    private val states = listOf("pending", "approved", "rejected")
    private var stateIndex = 0

    override val screenTitle = "Moderate Reviews"
    override val emptyText = "No reviews in this list."

    override suspend fun loadRows(): FOutcome<List<RowItem>> {
        val status = states[stateIndex]
        addLabel = "Showing: $status (tap to switch)"
        return when (val r = Net.fetch<List<ModerationItem>>(app, "GET", "/admin/reviews?status=$status")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> FOutcome.Ok(
                r.value.map { m ->
                    RowItem(
                        title = "${stars(m.rating)}  ${m.facultyName}",
                        subtitle = "${m.reviewerName.ifBlank { m.reviewerEmail }}: ${m.comment.ifBlank { "No comment" }}",
                        onClick = { decide(m) },
                    )
                },
            )
        }
    }

    override fun onAddClicked() {
        stateIndex = (stateIndex + 1) % states.size
        reload()
    }

    private fun decide(m: ModerationItem) {
        val actions = listOf("approved" to "Approve", "rejected" to "Reject", "pending" to "Move back to pending")
            .filter { it.first != m.status }
        chooseOne("Review by ${m.reviewerEmail}", actions.map { it.second }) { which ->
            request(
                { Net.fetch<FeatureOk>(app, "POST", "/admin/reviews/${m.id}/status", Net.encode(ReviewStatusInput(actions[which].first))) },
                onOk = {
                    toast("Updated")
                    reload()
                },
            )
        }
    }
}

class AdminUsersActivity : ListScreenActivity() {
    override val screenTitle = "Manage Users"
    override val searchHint: String? = "Search name or email"

    override suspend fun loadRows(): FOutcome<List<RowItem>> =
        when (val r = Net.fetch<List<AdmUser>>(app, "GET", "/admin/users")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> FOutcome.Ok(
                r.value.map { u ->
                    RowItem(
                        title = u.name.ifBlank { u.email },
                        subtitle = "${u.email} • ${u.role}",
                        onClick = { manage(u) },
                    )
                },
            )
        }

    private fun manage(u: AdmUser) {
        val toggle = if (u.role == "admin") "Make student" else "Make admin"
        chooseOne(u.email, listOf(toggle, "Reset password", "Remove user")) { which ->
            when (which) {
                0 -> request(
                    { Net.fetch<FeatureOk>(app, "POST", "/admin/users/${u.id}/role", Net.encode(AdmRoleInput(if (u.role == "admin") "student" else "admin"))) },
                    onOk = {
                        toast("Role updated")
                        reload()
                    },
                )
                1 -> confirmAction("Reset password", "Create a temporary password for ${u.email}?", "Reset") {
                    request(
                        { Net.fetch<TempPassword>(app, "POST", "/admin/users/${u.id}/reset-password") },
                        onOk = { t ->
                            MaterialAlertDialogBuilder(this)
                                .setTitle("Temporary password")
                                .setMessage("Give this to ${u.email}:\n\n${t.temporaryPassword}\n\nThey should sign in and change it from Profile.")
                                .setPositiveButton("Done", null)
                                .show()
                        },
                    )
                }
                else -> confirmAction("Remove user", "Remove ${u.email}? Their enrollments, reminders and reviews are deleted too.", "Remove") {
                    request(
                        { Net.fetch<FeatureOk>(app, "DELETE", "/admin/users/${u.id}") },
                        onOk = {
                            toast("User removed")
                            reload()
                        },
                    )
                }
            }
        }
    }
}

class AdminFacultyActivity : ListScreenActivity() {
    override val screenTitle = "Manage Faculty"
    override val searchHint: String? = "Search faculty"
    override val emptyText = "No faculty yet."

    override suspend fun loadRows(): FOutcome<List<RowItem>> {
        addLabel = "Add faculty"
        return when (val r = Net.fetch<List<FacultyCard>>(app, "GET", "/faculty")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> FOutcome.Ok(
                r.value.map { f ->
                    RowItem(
                        title = f.name,
                        subtitle = facultySubtitle(f),
                        onClick = {
                            confirmAction("Remove faculty", "Remove ${f.name} and all their reviews?", "Remove") {
                                request(
                                    { Net.fetch<FeatureOk>(app, "DELETE", "/admin/faculty/${f.id}") },
                                    onOk = {
                                        toast("Removed")
                                        reload()
                                    },
                                )
                            }
                        },
                    )
                },
            )
        }
    }

    override fun onAddClicked() {
        showForm(
            "Add faculty",
            listOf(FormField("name", "Full name"), FormField("dept", "Department (optional)")),
            positive = "Add",
        ) { v, close ->
            request(
                { Net.fetch<FeatureOk>(app, "POST", "/admin/faculty", Net.encode(FacultyInput(v["name"].orEmpty(), v["dept"].orEmpty()))) },
                onOk = {
                    close(true)
                    reload()
                },
                onFail = {
                    toast(it)
                    close(false)
                },
            )
        }
    }
}

class AdminCoursesActivity : ListScreenActivity() {
    override val screenTitle = "Manage Courses"
    override val searchHint: String? = "Search courses"
    override val emptyText = "No courses yet."

    override suspend fun loadRows(): FOutcome<List<RowItem>> {
        addLabel = "Add course"
        return when (val r = Net.fetch<List<AdmCourse>>(app, "GET", "/admin/manage/courses")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> FOutcome.Ok(
                r.value.map { c ->
                    RowItem(
                        title = "${c.code} - ${c.name}",
                        subtitle = "${"%.1f".format(c.credit ?: 0.0)} credits" + (c.department?.takeIf { it.isNotBlank() }?.let { " • $it" } ?: ""),
                        onClick = { manage(c) },
                    )
                },
            )
        }
    }

    override fun onAddClicked() = form(null)

    private fun manage(c: AdmCourse) {
        chooseOne(c.code, listOf("Edit course", "Delete course")) { which ->
            if (which == 0) {
                form(c)
            } else {
                confirmAction("Delete course", "Delete ${c.code}? Its resources, enrollments and events are deleted too.", "Delete") {
                    request(
                        { Net.fetch<FeatureOk>(app, "DELETE", "/admin/manage/courses/${c.id}") },
                        onOk = {
                            toast("Course deleted")
                            reload()
                        },
                    )
                }
            }
        }
    }

    private fun form(existing: AdmCourse?) {
        showForm(
            if (existing == null) "Add course" else "Edit course",
            listOf(
                FormField("code", "Course code (e.g. CSE 489)", existing?.code.orEmpty()),
                FormField("name", "Course name", existing?.name.orEmpty()),
                FormField("credit", "Credit", (existing?.credit ?: 3.0).toString(), numeric = true),
                FormField("dept", "Department (optional)", existing?.department.orEmpty()),
            ),
        ) { v, close ->
            val body = Net.encode(AdmCourseInput(v["code"].orEmpty(), v["name"].orEmpty(), v["credit"]?.toDoubleOrNull() ?: 3.0, v["dept"].orEmpty()))
            request(
                {
                    if (existing == null) Net.fetch<FeatureOk>(app, "POST", "/admin/manage/courses", body)
                    else Net.fetch<FeatureOk>(app, "PUT", "/admin/manage/courses/${existing.id}", body)
                },
                onOk = {
                    close(true)
                    reload()
                },
                onFail = {
                    toast(it)
                    close(false)
                },
            )
        }
    }
}

class AdminResourcesActivity : ListScreenActivity() {
    override val screenTitle = "Publish Resources"
    override val searchHint: String? = "Search resources"
    override val emptyText = "No resources yet."

    override suspend fun loadRows(): FOutcome<List<RowItem>> {
        addLabel = "Add resource link"
        return when (val r = Net.fetch<List<AdmResource>>(app, "GET", "/admin/manage/resources")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> FOutcome.Ok(
                r.value.map { x ->
                    RowItem(
                        title = x.title,
                        subtitle = "${x.courseCode} • ${x.type}\n${x.url}",
                        onClick = { manage(x) },
                    )
                },
            )
        }
    }

    override fun onAddClicked() = withCourses { form(null, it) }

    private fun withCourses(then: (List<AdmCourse>) -> Unit) {
        request({ Net.fetch<List<AdmCourse>>(app, "GET", "/admin/manage/courses") }, onOk = { list ->
            if (list.isEmpty()) toast("Add a course first") else then(list)
        })
    }

    private fun manage(x: AdmResource) {
        chooseOne(x.title, listOf("Edit resource", "Delete resource")) { which ->
            if (which == 0) {
                withCourses { form(x, it) }
            } else {
                confirmAction("Delete resource", "Delete \"${x.title}\"?", "Delete") {
                    request(
                        { Net.fetch<FeatureOk>(app, "DELETE", "/admin/manage/resources/${x.id}") },
                        onOk = {
                            toast("Resource deleted")
                            reload()
                        },
                    )
                }
            }
        }
    }

    private fun form(existing: AdmResource?, courses: List<AdmCourse>) {
        val labels = courses.associate { "${it.code} - ${it.name}" to it.id }
        val current = courses.firstOrNull { it.id == existing?.courseId }?.let { "${it.code} - ${it.name}" } ?: labels.keys.first()
        showForm(
            if (existing == null) "Add resource" else "Edit resource",
            listOf(
                FormField("course", "Course", current, choices = labels.keys.toList()),
                FormField("type", "Type", existing?.type ?: RESOURCE_TYPES[0], choices = RESOURCE_TYPES),
                FormField("title", "Title", existing?.title.orEmpty()),
                FormField("url", "Link (https://...)", existing?.url.orEmpty()),
            ),
        ) { v, close ->
            val courseId = labels[v["course"]] ?: -1
            val body = Net.encode(AdmResourceInput(courseId, v["title"].orEmpty(), v["type"].orEmpty(), v["url"].orEmpty()))
            request(
                {
                    if (existing == null) Net.fetch<FeatureOk>(app, "POST", "/admin/manage/resources", body)
                    else Net.fetch<FeatureOk>(app, "PUT", "/admin/manage/resources/${existing.id}", body)
                },
                onOk = {
                    close(true)
                    reload()
                },
                onFail = {
                    toast(it)
                    close(false)
                },
            )
        }
    }
}
