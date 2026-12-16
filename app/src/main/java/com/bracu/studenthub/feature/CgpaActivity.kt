package com.bracu.studenthub.feature

import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** CGPA and grade calculator. Everything is stored on the phone; nothing is sent to the server. */
class CgpaActivity : ListScreenActivity() {
    override val screenTitle = "CGPA Calculator"

    private var state = CgpaState()

    override suspend fun loadRows(): FOutcome<List<RowItem>> {
        state = CgpaStore.load(this)
        addLabel = "Add course"
        val rows = mutableListOf<RowItem>()
        val gpa = CgpaMath.semesterGpa(state.courses)
        val cgpa = CgpaMath.cgpa(state)

        rows += RowItem("RESULT", header = true)
        rows += RowItem(
            title = "Semester GPA: ${CgpaMath.fmt(gpa)}",
            subtitle = "${fmtCredits(CgpaMath.semesterCredits(state.courses))} credits this semester",
        )
        rows += RowItem(
            title = "CGPA after this semester: ${CgpaMath.fmt(cgpa)}",
            subtitle = "Over ${fmtCredits(CgpaMath.totalCredits(state))} credits in total",
        )

        rows += RowItem("BEFORE THIS SEMESTER", header = true)
        rows += RowItem(
            title = "Current CGPA: ${CgpaMath.fmt(if (state.priorCredits > 0) state.priorCgpa else null)}",
            subtitle = "${fmtCredits(state.priorCredits)} credits completed. Tap to change.",
            onClick = { editPrior() },
        )

        rows += RowItem("THIS SEMESTER", header = true)
        if (state.courses.isEmpty()) {
            rows += RowItem("No courses yet", "Add them with the button below, or import your enrolled courses.")
        }
        state.courses.forEachIndexed { i, c ->
            rows += RowItem(
                title = "${c.name} • ${fmtCredits(c.credits)} credits",
                subtitle = "Grade ${c.grade} (${"%.1f".format(GradeScale.of(c.grade))})",
                onClick = { manage(i) },
            )
        }
        rows += RowItem(
            title = "Import my enrolled courses",
            subtitle = "Adds your current courses with their credits, grade A to start with",
            onClick = { importCourses() },
        )

        rows += RowItem("GOAL", header = true)
        rows += RowItem(
            title = "What do I need to reach a target CGPA?",
            subtitle = "Shows the GPA you need next semester",
            onClick = { goal() },
        )

        rows += RowItem("GRADE SCALE", header = true)
        rows += RowItem(
            title = GradeScale.points.entries.joinToString("   ") { "${it.key} ${"%.1f".format(it.value)}" },
            subtitle = "Retakes are not handled: enter each course once with its final grade.",
        )
        return FOutcome.Ok(rows)
    }

    private fun fmtCredits(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else "%.1f".format(v)

    override fun onAddClicked() = courseForm(null)

    private fun save(newState: CgpaState) {
        state = newState
        CgpaStore.save(this, newState)
        reload()
    }

    private fun courseForm(index: Int?) {
        val existing = index?.let { state.courses.getOrNull(it) }
        showForm(
            title = if (existing == null) "Add course" else "Edit course",
            fields = listOf(
                FormField("name", "Course (e.g. CSE 220)", existing?.name.orEmpty()),
                FormField("credits", "Credits", (existing?.credits ?: 3.0).let { fmtCredits(it) }, numeric = true),
                FormField("grade", "Grade", existing?.grade ?: "A", choices = GradeScale.letters),
            ),
        ) { v, close ->
            val name = v["name"].orEmpty()
            val credits = v["credits"]?.toDoubleOrNull()
            val grade = v["grade"].orEmpty()
            if (name.isBlank() || credits == null || credits <= 0.0 || credits > 20.0 || grade !in GradeScale.points) {
                toast("Enter a course name, credits and a grade")
                close(false)
                return@showForm
            }
            val course = CgpaCourse(name, credits, grade)
            val list = state.courses.toMutableList()
            if (index == null) list.add(course) else list[index] = course
            save(state.copy(courses = list))
            close(true)
        }
    }

    private fun manage(index: Int) {
        chooseOne(state.courses[index].name, listOf("Edit course", "Remove course")) { which ->
            if (which == 0) {
                courseForm(index)
            } else {
                save(state.copy(courses = state.courses.filterIndexed { i, _ -> i != index }))
            }
        }
    }

    private fun editPrior() {
        showForm(
            title = "Before this semester",
            fields = listOf(
                FormField("cgpa", "Current CGPA (0 - 4.00)", if (state.priorCredits > 0) "%.2f".format(state.priorCgpa) else "", numeric = true),
                FormField("credits", "Credits completed so far", if (state.priorCredits > 0) fmtCredits(state.priorCredits) else "", numeric = true),
            ),
        ) { v, close ->
            val cgpa = v["cgpa"]?.toDoubleOrNull()
            val credits = v["credits"]?.toDoubleOrNull()
            if (cgpa == null || credits == null || cgpa < 0.0 || cgpa > 4.0 || credits < 0.0) {
                toast("Enter a CGPA between 0 and 4 and your completed credits")
                close(false)
                return@showForm
            }
            save(state.copy(priorCgpa = cgpa, priorCredits = credits))
            close(true)
        }
    }

    private fun importCourses() {
        request(
            { Net.fetch<List<EnrolledCourse>>(app, "GET", "/me/courses") },
            onOk = { enrolled ->
                val have = state.courses.map { it.name.trim().uppercase() }.toSet()
                val added = enrolled
                    .filter { it.code.trim().uppercase() !in have }
                    .map { CgpaCourse(it.code, it.credit ?: 3.0, "A") }
                if (added.isEmpty()) {
                    toast("No new courses to import")
                } else {
                    save(state.copy(courses = state.courses + added))
                    toast("Imported ${added.size} courses. Set the real grades by tapping each one.")
                }
            },
        )
    }

    private fun goal() {
        showForm(
            title = "Reach a target CGPA",
            fields = listOf(
                FormField("target", "Target CGPA", numeric = true),
                FormField("credits", "Credits you will take next semester", "15", numeric = true),
            ),
            positive = "Calculate",
        ) { v, close ->
            val target = v["target"]?.toDoubleOrNull()
            val credits = v["credits"]?.toDoubleOrNull()
            if (target == null || credits == null || target <= 0.0 || target > 4.0 || credits <= 0.0) {
                toast("Enter a target between 0 and 4 and the credits you will take")
                close(false)
                return@showForm
            }
            val need = CgpaMath.requiredGpa(state, target, credits)!!
            val message = when {
                need > 4.0 -> "A CGPA of ${"%.2f".format(target)} is out of reach in one semester of ${fmtCredits(credits)} credits (you would need ${"%.2f".format(need)}, above 4.00). Try a lower target or more credits."
                need <= 0.0 -> "You already meet a CGPA of ${"%.2f".format(target)}. Any GPA next semester keeps you above it."
                else -> "You need a GPA of ${"%.2f".format(need)} over ${fmtCredits(credits)} credits next semester to reach a CGPA of ${"%.2f".format(target)}."
            }
            close(true)
            MaterialAlertDialogBuilder(this).setTitle("Result").setMessage(message).setPositiveButton("OK", null).show()
        }
    }
}
