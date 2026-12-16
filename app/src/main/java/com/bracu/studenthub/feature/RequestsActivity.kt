package com.bracu.studenthub.feature

/** Students ask for missing material, and +1 requests from others. Admins see the queue in the dashboard. */
class RequestsActivity : ListScreenActivity() {
    override val screenTitle = "Material Requests"
    override val searchHint: String? = "Search requests"
    override val emptyText = "No requests yet. Tap the button to ask for material you need."

    override suspend fun loadRows(): FOutcome<List<RowItem>> {
        addLabel = if (isAdmin) null else "Request material"
        return when (val r = Net.fetch<List<MaterialRequest>>(app, "GET", "/requests")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> FOutcome.Ok(
                r.value.map { q ->
                    val status = when (q.status) {
                        "fulfilled" -> "Fulfilled: check the course resources"
                        "rejected" -> "Not available"
                        else -> "${q.votes} ${if (q.votes == 1) "student needs" else "students need"} this" +
                            (if (q.iVoted) " • you +1'd" else "") + (if (q.mine) " • your request" else "")
                    }
                    RowItem(
                        title = "${q.courseCode}: ${q.description}",
                        subtitle = status,
                        onClick = { act(q) },
                    )
                },
            )
        }
    }

    private fun act(q: MaterialRequest) {
        when {
            q.status != "open" && q.mine -> chooseOne(q.courseCode, listOf("Delete request")) { delete(q) }
            q.status != "open" -> Unit
            q.mine -> chooseOne(q.courseCode, listOf("Delete my request")) { delete(q) }
            else -> request(
                { Net.fetch<FeatureOk>(app, "POST", "/requests/${q.id}/vote") },
                onOk = { reload() },
            )
        }
    }

    private fun delete(q: MaterialRequest) {
        confirmAction("Delete request", "Delete your request for ${q.courseCode}?", "Delete") {
            request(
                { Net.fetch<FeatureOk>(app, "DELETE", "/requests/${q.id}") },
                onOk = {
                    toast("Request deleted")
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
            val labels = courses.associate { "${it.code} - ${it.name}" to it.id }
            showForm(
                title = "Request material",
                fields = listOf(
                    FormField("course", "Course", labels.keys.first(), choices = labels.keys.toList()),
                    FormField("text", "What do you need? (e.g. CSE 220 midterm past questions)", multiline = true),
                ),
                positive = "Send",
            ) { v, close ->
                val courseId = labels[v["course"]] ?: -1
                request(
                    { Net.fetch<FeatureOk>(app, "POST", "/requests", Net.encode(RequestInput(courseId, v["text"].orEmpty()))) },
                    onOk = {
                        close(true)
                        toast("Request sent")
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
}
