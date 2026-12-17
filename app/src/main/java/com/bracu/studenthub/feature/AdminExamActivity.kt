package com.bracu.studenthub.feature

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Admin: upload the official exam schedule (PDF or Excel). The server reads every row, shows a preview,
 * and on confirmation replaces the schedule of that exam type. Students see it immediately.
 */
class AdminExamActivity : ListScreenActivity() {
    override val screenTitle = "Exam Schedule Upload"

    private var pendingKind = "mid"

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) handleFile(uri)
    }

    override suspend fun loadRows(): FOutcome<List<RowItem>> {
        if (!isAdmin) {
            finish()
            return FOutcome.Ok(emptyList())
        }
        addLabel = "Upload exam schedule (PDF or Excel)"
        return when (val r = Net.fetch<List<ExamSummary>>(app, "GET", "/admin/exams/summary")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> {
                val rows = mutableListOf<RowItem>()
                rows += RowItem("PUBLISHED SCHEDULES" + (r.value.firstOrNull()?.semester?.takeIf { it.isNotBlank() }?.let { " • ${it.uppercase()}" } ?: ""), header = true)
                r.value.forEach { s ->
                    rows += RowItem(
                        title = ExamLogic.kindLabel(s.kind),
                        subtitle = if (s.exams == 0) "Not uploaded yet"
                        else "${s.exams} exam slots across ${s.courses} courses\n${s.firstDate?.let { ExamLogic.dateLabel(it) }} to ${s.lastDate?.let { ExamLogic.dateLabel(it) }}",
                    )
                }
                rows += RowItem("HOW IT WORKS", header = true)
                rows += RowItem(
                    title = "Upload the university's exam schedule file",
                    subtitle = "Columns: Course, Section, Date, Start Time, End Time, Room (a serial number and department are fine too). You always see a preview first.",
                )
                rows += RowItem(
                    title = "Uploading replaces that exam type",
                    subtitle = "Uploading a new Mid-Term file replaces the old Mid-Term schedule. Final is kept separately. Courses that do not exist yet are created and can be renamed in Manage Courses.",
                )
                FOutcome.Ok(rows)
            }
        }
    }

    override fun onAddClicked() {
        chooseOne("Which schedule is this?", listOf("Mid-Term", "Final")) { which ->
            pendingKind = if (which == 0) "mid" else "final"
            picker.launch(
                arrayOf(
                    "application/pdf",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "application/vnd.ms-excel",
                ),
            )
        }
    }

    private class Picked(val bytes: ByteArray?, val type: String?, val error: String?)

    private fun handleFile(uri: Uri) {
        toast("Reading file...")
        val kind = pendingKind
        uiScope.launch {
            val picked = withContext(Dispatchers.IO) { readFile(uri) }
            if (picked.error != null || picked.bytes == null || picked.type == null) {
                toast(picked.error ?: "Could not read the file")
                return@launch
            }
            val bytes = picked.bytes
            val type = picked.type
            request(
                { Net.upload<ExamPreview>(app, "/admin/exams/upload?apply=false&kind=$kind&type=$type", bytes) },
                onOk = { p -> showPreview(p, bytes, type, kind) },
            )
        }
    }

    private fun readFile(uri: Uri): Picked {
        var name = ""
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (i >= 0 && c.moveToFirst()) name = c.getString(i).orEmpty()
        }
        val mime = contentResolver.getType(uri).orEmpty()
        val ext = name.substringAfterLast('.', "").lowercase()
        val type = when {
            ext == "pdf" || mime == "application/pdf" -> "pdf"
            ext == "xlsx" || mime.contains("spreadsheetml") -> "xlsx"
            ext == "xls" || mime == "application/vnd.ms-excel" -> "xls"
            else -> return Picked(null, null, "Choose a PDF or Excel (.xlsx / .xls) file")
        }
        val bytes = try {
            contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (e: Exception) {
            null
        } ?: return Picked(null, null, "Could not open the file")
        if (bytes.size > 5 * 1024 * 1024) return Picked(null, null, "File is too large (max 5 MB)")
        return Picked(bytes, type, null)
    }

    private fun showPreview(p: ExamPreview, bytes: ByteArray, type: String, kind: String) {
        if (p.exams == 0) {
            MaterialAlertDialogBuilder(this)
                .setTitle("No exams found")
                .setMessage(
                    (p.note ?: "The file was read, but no exam rows could be recognised.") +
                        "\n\nLines that could not be read: ${p.skipped}\n\nExpected columns: Course, Section, Date (21-Nov-26), Start Time, End Time, Room.",
                )
                .setPositiveButton("OK", null)
                .show()
            return
        }
        val label = ExamLogic.kindLabel(kind)
        val msg = buildString {
            append("Found ${p.exams} exam slots across ${p.courses} courses.")
            if (p.firstDate != null && p.lastDate != null) {
                append("\nDates: ${ExamLogic.dateLabel(p.firstDate)} to ${ExamLogic.dateLabel(p.lastDate)}")
            }
            if (p.newCourseCount > 0) {
                append("\nNew courses to create: ${p.newCourseCount}")
                append(" (${p.newCourses.joinToString(", ")}${if (p.newCourseCount > p.newCourses.size) ", ..." else ""})")
            }
            if (p.skipped > 0) append("\nLines that could not be read: ${p.skipped}")
            append("\n\nExamples:\n")
            append(p.sample.joinToString("\n"))
            append("\n\nThis replaces the current $label schedule for everyone.")
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Publish $label schedule?")
            .setMessage(msg)
            .setPositiveButton("Publish") { _, _ ->
                toast("Publishing...")
                request(
                    { Net.upload<ExamPreview>(app, "/admin/exams/upload?apply=true&kind=$kind&type=$type", bytes) },
                    onOk = { done ->
                        toast("$label schedule published: ${done.exams} exam slots")
                        reload()
                    },
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
