package com.bracu.studenthub.feature

/** Course history of the student, one block per semester (the current one first). */
class SemestersActivity : ListScreenActivity() {
    override val screenTitle = "My Semesters"
    override val emptyText = "No semesters yet."

    override suspend fun loadRows(): FOutcome<List<RowItem>> =
        when (val r = Net.fetch<List<SemesterHistory>>(app, "GET", "/me/semesters")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> {
                val rows = mutableListOf<RowItem>()
                r.value.forEach { s ->
                    rows += RowItem(s.name.uppercase() + if (s.active) " • CURRENT" else "", header = true)
                    if (s.courses.isEmpty()) {
                        rows += RowItem(
                            title = "No courses picked yet",
                            subtitle = "Choose your courses in My Courses for this semester.",
                        )
                    }
                    s.courses.forEach { c ->
                        rows += RowItem(
                            title = "${c.code}${if (c.name.isNotBlank() && c.name != c.code) " - ${c.name}" else ""}",
                            subtitle = c.credit?.let { "${"%.1f".format(it)} credits" } ?: "",
                        )
                    }
                    if (!s.active && s.courses.isNotEmpty()) {
                        rows += RowItem(
                            title = "Add these courses to my CGPA calculator",
                            subtitle = "Then open the calculator to set the real grades",
                            onClick = { addToCgpa(s) },
                        )
                    }
                }
                FOutcome.Ok(rows)
            }
        }

    private fun addToCgpa(s: SemesterHistory) {
        val state = CgpaStore.load(this)
        val have = state.courses.map { it.name.trim().uppercase() }.toSet()
        val added = s.courses
            .filter { it.code.trim().uppercase() !in have }
            .map { CgpaCourse(it.code, it.credit ?: 3.0, "A") }
        if (added.isEmpty()) {
            toast("Those courses are already in the calculator")
        } else {
            CgpaStore.save(this, state.copy(courses = state.courses + added))
            toast("Added ${added.size} courses. Open the CGPA Calculator to set the grades.")
        }
    }
}

/** Admin: create semesters and choose which one students enroll in. Old semesters stay as history. */
class AdminSemestersActivity : ListScreenActivity() {
    override val screenTitle = "Manage Semesters"
    override val emptyText = "No semesters yet."

    override suspend fun loadRows(): FOutcome<List<RowItem>> {
        if (!isAdmin) {
            finish()
            return FOutcome.Ok(emptyList())
        }
        addLabel = "Add semester"
        return when (val r = Net.fetch<List<SemesterDto>>(app, "GET", "/semesters")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> {
                val rows = mutableListOf<RowItem>()
                rows += RowItem("SEMESTERS", header = true)
                r.value.forEach { s ->
                    rows += RowItem(
                        title = s.name + if (s.active) "  (current)" else "",
                        subtitle = if (s.active) "Students enroll and see exams for this semester" else "Tap to make current or delete",
                        onClick = { manage(s) },
                    )
                }
                rows += RowItem(
                    title = "Switching the current semester",
                    subtitle = "Students start with an empty course list and the exam schedule of the new semester. Everything from older semesters is kept as history.",
                )
                FOutcome.Ok(rows)
            }
        }
    }

    override fun onAddClicked() {
        showForm(
            title = "Add semester",
            fields = listOf(
                FormField("name", "Name (e.g. Spring 2027)"),
                FormField("activate", "Make it the current semester?", "No", choices = listOf("No", "Yes")),
            ),
            positive = "Add",
        ) { v, close ->
            val activate = v["activate"] == "Yes"
            val send = {
                request(
                    { Net.fetch<FeatureOk>(app, "POST", "/admin/semesters", Net.encode(SemesterInput(v["name"].orEmpty(), activate))) },
                    onOk = {
                        close(true)
                        toast("Semester added")
                        reload()
                    },
                    onFail = {
                        toast(it)
                        close(false)
                    },
                )
            }
            if (activate) {
                confirmAction("Make current?", "Students will start with an empty course list for ${v["name"]}.", "Make current") { send() }
                close(false)
            } else {
                send()
            }
        }
    }

    private fun manage(s: SemesterDto) {
        if (s.active) {
            toast("${s.name} is the current semester")
            return
        }
        chooseOne(s.name, listOf("Make current semester", "Delete (only if empty)")) { which ->
            if (which == 0) {
                confirmAction("Switch semester", "Make ${s.name} current? Students will start with an empty course list.", "Switch") {
                    request(
                        { Net.fetch<FeatureOk>(app, "POST", "/admin/semesters/${s.id}/activate") },
                        onOk = {
                            toast("${s.name} is now current")
                            reload()
                        },
                    )
                }
            } else {
                request(
                    { Net.fetch<FeatureOk>(app, "DELETE", "/admin/semesters/${s.id}") },
                    onOk = {
                        toast("Deleted")
                        reload()
                    },
                )
            }
        }
    }
}
