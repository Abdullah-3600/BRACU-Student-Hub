package com.bracu.studenthub.feature

import android.content.Context
import android.content.Intent

internal fun stars(rating: Int): String = "★".repeat(rating.coerceIn(0, 5)) + "☆".repeat(5 - rating.coerceIn(0, 5))

internal fun statusLabel(status: String): String = when (status) {
    "approved" -> "approved"
    "rejected" -> "rejected by a moderator"
    else -> "waiting for approval"
}

internal fun facultySubtitle(f: FacultyCard): String {
    val parts = mutableListOf<String>()
    val dept = f.department
    if (!f.abbreviation.isNullOrBlank()) parts.add(f.abbreviation)
    if (!dept.isNullOrBlank()) parts.add(dept)
    val avg = f.avgRating
    parts.add(if (avg == null) "No reviews yet" else "★ ${"%.1f".format(avg)} (${f.reviewCount} reviews)")
    return parts.joinToString(" • ")
}

/** Wireframe screen 5: search faculty, see average rating and review count. */
class FacultyListActivity : ListScreenActivity() {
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
                        searchText = "${f.name} ${f.department.orEmpty()}",
                        onClick = { FacultyDetailActivity.open(this, f.id, f.name) },
                    )
                },
            )
        }
}

/** One faculty member: summary, my own review (any status) and approved reviews from others. */
class FacultyDetailActivity : ListScreenActivity() {
    private val facultyId: Int get() = intent.getIntExtra(EXTRA_ID, -1)
    private var mine: FacultyReview? = null

    override val screenTitle: String get() = intent.getStringExtra(EXTRA_NAME) ?: "Faculty"
    override val emptyText = "Nothing to show."

    override suspend fun loadRows(): FOutcome<List<RowItem>> =
        when (val r = Net.fetch<FacultyDetail>(app, "GET", "/faculty/$facultyId/reviews")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> {
                val d = r.value
                mine = d.mine
                addLabel = when {
                    isAdmin -> null
                    d.mine == null -> "Write a review"
                    else -> "Edit my review"
                }
                val rows = mutableListOf<RowItem>()
                rows += RowItem(d.faculty.name, facultySubtitle(d.faculty))
                val m = d.mine
                if (m != null) {
                    rows += RowItem("YOUR REVIEW", header = true)
                    rows += RowItem(
                        title = "${stars(m.rating)} (${statusLabel(m.status)})",
                        subtitle = m.comment.ifBlank { "No comment" },
                        onClick = { manageMine() },
                    )
                }
                rows += RowItem("REVIEWS", header = true)
                if (d.reviews.isEmpty()) {
                    rows += RowItem("No approved reviews from other students yet.")
                } else {
                    d.reviews.forEach { rv ->
                        rows += RowItem(
                            title = "${stars(rv.rating)}  by ${rv.reviewer}",
                            subtitle = rv.comment.ifBlank { "No comment" },
                        )
                    }
                }
                FOutcome.Ok(rows)
            }
        }

    override fun onAddClicked() = showReviewForm()

    private fun manageMine() {
        chooseOne("Your review", listOf("Edit review", "Delete review")) { which ->
            if (which == 0) {
                showReviewForm()
            } else {
                confirmAction("Delete review", "Remove your review of this faculty member?", "Delete") {
                    request(
                        { Net.fetch<FeatureOk>(app, "DELETE", "/faculty/$facultyId/review") },
                        onOk = {
                            toast("Review deleted")
                            reload()
                        },
                    )
                }
            }
        }
    }

    private fun showReviewForm() {
        val existing = mine
        showForm(
            title = if (existing == null) "Write a review" else "Edit your review",
            fields = listOf(
                FormField("rating", "Rating (5 = best)", value = existing?.rating?.toString() ?: "5", choices = listOf("5", "4", "3", "2", "1")),
                FormField("comment", "Comment (optional)", value = existing?.comment.orEmpty(), multiline = true),
            ),
            positive = "Submit",
        ) { values, close ->
            val rating = values["rating"]?.toIntOrNull() ?: 0
            request(
                { Net.fetch<FeatureOk>(app, "PUT", "/faculty/$facultyId/review", Net.encode(ReviewInput(rating, values["comment"].orEmpty()))) },
                onOk = {
                    close(true)
                    toast("Thanks! Your review will appear after a moderator approves it.")
                    reload()
                },
                onFail = {
                    toast(it)
                    close(false)
                },
            )
        }
    }

    companion object {
        private const val EXTRA_ID = "faculty_id"
        private const val EXTRA_NAME = "faculty_name"

        fun open(context: Context, id: Int, name: String) {
            context.startActivity(
                Intent(context, FacultyDetailActivity::class.java)
                    .putExtra(EXTRA_ID, id)
                    .putExtra(EXTRA_NAME, name),
            )
        }
    }
}
