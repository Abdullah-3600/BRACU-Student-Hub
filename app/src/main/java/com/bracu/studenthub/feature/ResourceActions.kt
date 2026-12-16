package com.bracu.studenthub.feature

import android.content.Context
import com.bracu.studenthub.StudentHubApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Long-press menu on a resource: rate it or report a broken link. */
fun showResourceOptions(context: Context, resourceId: Int, title: String, myRating: Int?, onDone: () -> Unit) {
    val app = context.applicationContext as StudentHubApp
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    context.chooseOne(title, listOf("Rate this resource", "Report a broken or wrong link")) { which ->
        if (which == 0) {
            context.showForm(
                title = "Rate this resource",
                fields = listOf(FormField("rating", "Rating (5 = best)", myRating?.toString() ?: "5", choices = listOf("5", "4", "3", "2", "1"))),
                positive = "Submit",
            ) { v, close ->
                scope.launch {
                    val r = Net.fetch<FeatureOk>(app, "PUT", "/resources/$resourceId/rating", Net.encode(RatingInput(v["rating"]?.toIntOrNull() ?: 0)))
                    if (r is FOutcome.Ok) {
                        context.featureToast("Thanks for rating")
                        close(true)
                        onDone()
                    } else if (r is FOutcome.Fail) {
                        context.featureToast(r.message)
                        close(false)
                    }
                }
            }
        } else {
            context.showForm(
                title = "Report this link",
                fields = listOf(FormField("reason", "What is wrong? (optional)", multiline = true)),
                positive = "Report",
            ) { v, close ->
                scope.launch {
                    val r = Net.fetch<FeatureOk>(app, "POST", "/resources/$resourceId/report", Net.encode(ReportInput(v["reason"].orEmpty())))
                    if (r is FOutcome.Ok) {
                        context.featureToast("Reported. An admin will check it.")
                        close(true)
                    } else if (r is FOutcome.Fail) {
                        context.featureToast(r.message)
                        close(false)
                    }
                }
            }
        }
    }
}
