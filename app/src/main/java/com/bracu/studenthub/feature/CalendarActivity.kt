package com.bracu.studenthub.feature

import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Academic Calendar: upcoming events plus your exams (for your chosen sections), grouped by month. */
class CalendarActivity : ListScreenActivity() {
    override val screenTitle = "Academic Calendar"
    override val emptyText = "No upcoming events."

    private class Entry(val whenAt: ZonedDateTime, val title: String, val details: String)

    override suspend fun loadRows(): FOutcome<List<RowItem>> {
        val events = when (val r = Net.fetch<List<CalEvent>>(app, "GET", "/events")) {
            is FOutcome.Fail -> return r
            is FOutcome.Ok -> r.value
        }
        // Exams are optional: if they cannot be loaded the calendar still shows the events.
        val exams = (Net.fetch<List<ExamSlot>>(app, "GET", "/me/exams") as? FOutcome.Ok)?.value.orEmpty()
        return FOutcome.Ok(buildRows(events, ExamLogic.build(this, exams).visible))
    }

    private fun buildRows(events: List<CalEvent>, exams: List<ExamSlot>): List<RowItem> {
        val zone = ZoneId.systemDefault()
        val entries = mutableListOf<Entry>()
        val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

        for (e in events) {
            val whenAt = try {
                OffsetDateTime.parse(e.eventDate).atZoneSameInstant(zone)
            } catch (ex: Exception) {
                continue
            }
            val details = mutableListOf(timeFormat.format(whenAt))
            e.courseCode?.takeIf { it.isNotBlank() }?.let { details.add(it) }
            details.add(if (e.personal) "Personal reminder" else "Official")
            entries.add(Entry(whenAt, e.title, details.joinToString(" • ")))
        }
        val today = LocalDate.now()
        for (x in exams) {
            val date = ExamLogic.parseDate(x.date) ?: continue
            if (date.isBefore(today)) continue
            val whenAt = date.atTime(LocalTime.of(x.startMin / 60, x.startMin % 60)).atZone(zone)
            entries.add(
                Entry(
                    whenAt,
                    "${x.courseCode} ${ExamLogic.kindLabel(x.kind)} exam",
                    "${ExamLogic.time(x.startMin)} - ${ExamLogic.time(x.endMin)} • Room ${x.room}" +
                        (if (x.section.isNotBlank()) " • Sec ${x.section}" else ""),
                ),
            )
        }
        entries.sortBy { it.whenAt.toInstant() }

        val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())
        val rows = mutableListOf<RowItem>()
        var currentMonth: YearMonth? = null
        for (entry in entries) {
            val month = YearMonth.from(entry.whenAt)
            if (month != currentMonth) {
                currentMonth = month
                val name = month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
                rows += RowItem("${name.uppercase()} ${month.year}", header = true)
            }
            rows += RowItem(title = "${dayFormat.format(entry.whenAt)} - ${entry.title}", subtitle = entry.details)
        }
        return rows
    }
}
