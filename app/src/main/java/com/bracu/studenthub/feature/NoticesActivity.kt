package com.bracu.studenthub.feature

import android.content.Context
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Remembers the newest notice the student has seen, for the "new" counter on Home. */
object NoticePrefs {
    private fun prefs(c: Context) = c.getSharedPreferences("notice_prefs", Context.MODE_PRIVATE)
    fun lastSeen(c: Context): Int = prefs(c).getInt("last_seen", 0)
    fun markSeen(c: Context, id: Int) {
        if (id > lastSeen(c)) prefs(c).edit().putInt("last_seen", id).apply()
    }
}

fun noticeDate(millis: Long): String =
    DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH).format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

/** Notices from the admins. Pinned ones stay on top. Course notices reach only students enrolled in that course. */
class NoticesActivity : ListScreenActivity() {
    override val screenTitle = "Notices"
    override val emptyText = "No notices yet."

    override suspend fun loadRows(): FOutcome<List<RowItem>> {
        addLabel = if (isAdmin) "Post a notice" else null
        return when (val r = Net.fetch<List<Notice>>(app, "GET", "/notices")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> {
                r.value.maxOfOrNull { it.id }?.let { NoticePrefs.markSeen(this, it) }
                val rows = mutableListOf<RowItem>()
                var section = ""
                r.value.forEach { n ->
                    val heading = if (n.pinned) "PINNED" else "LATEST"
                    if (heading != section) {
                        section = heading
                        rows += RowItem(heading, header = true)
                    }
                    val tag = n.courseCode?.let { "$it • " } ?: ""
                    rows += RowItem(
                        title = n.title,
                        subtitle = tag + noticeDate(n.postedAt) + " • " + n.author + "\n" + n.body.take(160) + if (n.body.length > 160) "..." else "",
                        onClick = { open(n) },
                    )
                }
                FOutcome.Ok(rows)
            }
        }
    }

    private fun open(n: Notice) {
        if (!isAdmin) {
            MaterialAlertDialogBuilder(this)
                .setTitle(n.title)
                .setMessage((n.courseCode?.let { "$it\n\n" } ?: "") + n.body + "\n\n" + noticeDate(n.postedAt) + " • " + n.author)
                .setPositiveButton("Close", null)
                .show()
            return
        }
        chooseOne(n.title, listOf("Read", if (n.pinned) "Unpin" else "Pin to top", "Delete")) { which ->
            when (which) {
                0 -> MaterialAlertDialogBuilder(this).setTitle(n.title).setMessage(n.body).setPositiveButton("Close", null).show()
                1 -> request(
                    { Net.fetch<FeatureOk>(app, "POST", "/admin/notices/${n.id}/pin", Net.encode(PinInput(!n.pinned))) },
                    onOk = { reload() },
                )
                else -> confirmAction("Delete notice", "Delete \"${n.title}\" for everyone?", "Delete") {
                    request(
                        { Net.fetch<FeatureOk>(app, "DELETE", "/admin/notices/${n.id}") },
                        onOk = {
                            toast("Notice deleted")
                            reload()
                        },
                    )
                }
            }
        }
    }

    override fun onAddClicked() {
        request({ Net.fetch<List<AdmCourse>>(app, "GET", "/admin/manage/courses") }, onOk = { courses ->
            val audiences = linkedMapOf<String, Int?>("Everyone" to null)
            courses.forEach { audiences["Only ${it.code} students"] = it.id }
            showForm(
                title = "Post a notice",
                fields = listOf(
                    FormField("title", "Title"),
                    FormField("body", "Message", multiline = true),
                    FormField("audience", "Who sees it?", "Everyone", choices = audiences.keys.toList()),
                    FormField("pinned", "Pin to top?", "No", choices = listOf("No", "Yes")),
                ),
                positive = "Post",
            ) { v, close ->
                val body = NoticeInput(v["title"].orEmpty(), v["body"].orEmpty(), audiences[v["audience"]], v["pinned"] == "Yes")
                request(
                    { Net.fetch<FeatureOk>(app, "POST", "/admin/notices", Net.encode(body)) },
                    onOk = {
                        close(true)
                        toast("Notice posted")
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
