package com.bracu.studenthub.feature

import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Academic Calendar: the same upcoming events as Deadlines, grouped by month. */
class CalendarActivity : ListScreenActivity() {
    override val screenTitle = "Academic Calendar"
    override val emptyText = "No upcoming events."

    override suspend fun loadRows(): FOutcome<List<RowItem>> =
        when (val r = Net.fetch<List<CalEvent>>(app, "GET", "/events")) {
            is FOutcome.Fail -> r
            is FOutcome.Ok -> FOutcome.Ok(buildRows(r.value))
        }

    private fun buildRows(events: List<CalEvent>): List<RowItem> {
        val zone = ZoneId.systemDefault()
        val dated = events.mapNotNull { e ->
            try {
                e to OffsetDateTime.parse(e.eventDate).atZoneSameInstant(zone)
            } catch (ex: Exception) {
                null
            }
        }.sortedBy { it.second.toInstant() }

        val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())
        val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
        val rows = mutableListOf<RowItem>()
        var currentMonth: YearMonth? = null
        for ((event, whenAt) in dated) {
            val month = YearMonth.from(whenAt)
            if (month != currentMonth) {
                currentMonth = month
                val name = month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
                rows += RowItem("${name.uppercase()} ${month.year}", header = true)
            }
            val details = mutableListOf(timeFormat.format(whenAt))
            event.courseCode?.takeIf { it.isNotBlank() }?.let { details.add(it) }
            details.add(if (event.personal) "Personal reminder" else "Official")
            rows += RowItem(
                title = "${dayFormat.format(whenAt)} - ${event.title}",
                subtitle = details.joinToString(" • "),
            )
        }
        return rows
    }
}
