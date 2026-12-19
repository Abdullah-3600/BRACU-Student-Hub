package com.bracu.studenthub.feature

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Admin: upload the class routine Excel sheet. Every row is linked to real course, faculty and room records,
 * new ones are created, and the routine of the current semester is replaced after a preview.
 */
class AdminRoutineActivity : ListScreenActivity() {
    override val screenTitle = "Class Routine Upload"

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) handleFile(uri)
    }

    override suspend fun loadRows(): FOutcome<List<RowItem>> {
        if (!isAdmin) {
            finish()
            return FOutcome.Ok(emptyList())
        }
        addLabel = "Upload class routine (PDF or Excel)"
        return when (val r = Net.fetch<RoutineSummary>(app, "GET", "/admin/routine/summary")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> {
                val s = r.value
                FOutcome.Ok(
                    listOf(
                        RowItem("CURRENT ROUTINE" + if (s.semester.isNotBlank()) " • ${s.semester.uppercase()}" else "", header = true),
                        RowItem(
                            title = if (s.classes == 0) "No routine uploaded yet" else "${s.classes} classes",
                            subtitle = if (s.classes == 0) "Upload the Excel sheet below"
                            else "${s.courses} courses • ${s.faculty} faculty • ${s.rooms} rooms",
                        ),
                        RowItem("EXPECTED FORMAT", header = true),
                        RowItem(
                            title = "Excel (most reliable): one row per class",
                            subtitle = "Course (e.g. CSE 220), Section, Day (Sun, Mon... or ST / MW / RA), Start, End, Faculty name, Faculty initial, Room. Column order does not matter, but the first row must be the header.",
                        ),
                        RowItem(
                            title = "PDF: one line per class",
                            subtitle = "The PDF must contain real text (not a scan). Each line needs a course code, day(s), a time range and the room, e.g. CSE220 2 ST 08:00 AM - 09:20 AM 09F-12C ABC. A timetable grid will not read well: use Excel for that.",
                        ),
                        RowItem(
                            title = "Linked to the rest of the app",
                            subtitle = "Courses, faculty and rooms are matched with existing records, or created if new. Students see their classes on Home, and faculty names open their reviews.",
                        ),
                        RowItem(
                            title = "Uploading replaces the whole routine",
                            subtitle = "You always see a preview first. The routine belongs to the current semester.",
                        ),
                    ),
                )
            }
        }
    }

    override fun onAddClicked() {
        picker.launch(
            arrayOf(
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/vnd.ms-excel",
            ),
        )
    }

    private class Picked(val bytes: ByteArray?, val type: String?, val error: String?)

    private fun handleFile(uri: Uri) {
        toast("Reading file...")
        uiScope.launch {
            val picked = withContext(Dispatchers.IO) { readFile(uri) }
            if (picked.error != null || picked.bytes == null || picked.type == null) {
                toast(picked.error ?: "Could not read the file")
                return@launch
            }
            val bytes = picked.bytes
            val type = picked.type
            request(
                { Net.upload<RoutinePreview>(app, "/admin/routine/upload?apply=false&type=$type", bytes) },
                onOk = { p -> showPreview(p, bytes, type) },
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

    private fun showPreview(p: RoutinePreview, bytes: ByteArray, type: String) {
        if (p.classes == 0) {
            MaterialAlertDialogBuilder(this)
                .setTitle("No classes found")
                .setMessage(
                    (p.note ?: "The file was read, but no class rows could be recognised.") +
                        "\n\nRows that could not be read: ${p.skipped}",
                )
                .setPositiveButton("OK", null)
                .show()
            return
        }
        val msg = buildString {
            append("Found ${p.classes} classes: ${p.courses} courses, ${p.faculty} faculty, ${p.rooms} rooms.")
            if (p.newCourses + p.newFaculty + p.newRooms > 0) {
                append("\nNew records to create: ${p.newCourses} courses, ${p.newFaculty} faculty, ${p.newRooms} rooms.")
            }
            if (p.skipped > 0) append("\nRows that could not be read: ${p.skipped}")
            append("\n\nExamples:\n")
            append(p.sample.joinToString("\n"))
            append("\n\nThis replaces the current class routine for everyone.")
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Replace the class routine?")
            .setMessage(msg)
            .setPositiveButton("Replace") { _, _ ->
                toast("Publishing...")
                request(
                    { Net.upload<RoutinePreview>(app, "/admin/routine/upload?apply=true&type=$type", bytes) },
                    onOk = { done ->
                        toast("Routine updated: ${done.classes} classes")
                        reload()
                    },
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
