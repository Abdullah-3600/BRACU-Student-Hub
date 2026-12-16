package com.bracu.studenthub.feature

import com.bracu.studenthub.openLink

/** Admin queue of material requests, most wanted first. */
class AdminRequestsActivity : ListScreenActivity() {
    override val screenTitle = "Material Requests"
    override val emptyText = "No open requests."

    override suspend fun loadRows(): FOutcome<List<RowItem>> =
        when (val r = Net.fetch<List<AdminRequest>>(app, "GET", "/admin/requests")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> FOutcome.Ok(
                r.value.map { q ->
                    RowItem(
                        title = "${q.courseCode}: ${q.description}",
                        subtitle = "${q.votes} ${if (q.votes == 1) "vote" else "votes"} • asked by ${q.requester}",
                        onClick = {
                            chooseOne(q.courseCode, listOf("Mark fulfilled (I published it)", "Reject")) { which ->
                                val status = if (which == 0) "fulfilled" else "rejected"
                                request(
                                    { Net.fetch<FeatureOk>(app, "POST", "/admin/requests/${q.id}/status", Net.encode(RequestStatusInput(status))) },
                                    onOk = {
                                        toast("Updated")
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

/** Admin queue of resource links students reported as broken or wrong. */
class AdminReportsActivity : ListScreenActivity() {
    override val screenTitle = "Reported Links"
    override val emptyText = "No reported links."

    override suspend fun loadRows(): FOutcome<List<RowItem>> =
        when (val r = Net.fetch<List<ReportGroup>>(app, "GET", "/admin/reports")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> FOutcome.Ok(
                r.value.map { g ->
                    RowItem(
                        title = "${g.title} (${g.courseCode})",
                        subtitle = "${g.reports} ${if (g.reports == 1) "report" else "reports"}" +
                            (if (g.reasons.isNotEmpty()) ": ${g.reasons.joinToString("; ")}" else ""),
                        onClick = { manage(g) },
                    )
                },
            )
        }

    private fun manage(g: ReportGroup) {
        chooseOne(g.title, listOf("Open the link", "Link is fine, dismiss reports", "Remove this resource")) { which ->
            when (which) {
                0 -> openLink(g.url)
                1 -> resolve(g, "dismiss", "Reports dismissed")
                else -> confirmAction("Remove resource", "Delete \"${g.title}\" for everyone?", "Remove") {
                    resolve(g, "remove", "Resource removed")
                }
            }
        }
    }

    private fun resolve(g: ReportGroup, action: String, done: String) {
        request(
            { Net.fetch<FeatureOk>(app, "POST", "/admin/reports/resource/${g.resourceId}/resolve", Net.encode(ResolveInput(action))) },
            onOk = {
                toast(done)
                reload()
            },
        )
    }
}
