package com.bracu.studenthub.server

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.poi.ss.usermodel.Cell
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.DateUtil
import org.apache.poi.ss.usermodel.WorkbookFactory
import java.io.ByteArrayInputStream
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ParsedExam(
    val code: String,
    val section: String,
    val date: String, // ISO yyyy-MM-dd
    val startMin: Int,
    val endMin: Int,
    val room: String,
    val dept: String,
)

class ParsedExams(val exams: List<ParsedExam>, val skipped: Int, val note: String? = null)

/**
 * Reads the university's exam schedule table. One row looks like
 *   1 ACT201 1 21-Nov-26 10:30 AM 12:00 PM 09G-31T BBS
 * (serial, course, section, date, start, end, room, department). The serial number is optional and the
 * section may contain spaces or suffixes such as "10- BDM", "05-PG" or "01 (V1V2)".
 * Works for the PDF and for an Excel sheet with the same columns.
 */
object ExamParser {
    private val ROW = Regex(
        "^\\s*(?:\\d+\\s+)?([A-Z]{3,4}\\d{3}[A-Z]?)\\s+(.+?)\\s+(\\d{1,2})-([A-Za-z]{3})-(\\d{2,4})\\s+" +
            "(\\d{1,2}):(\\d{2})\\s*([AaPp][Mm])\\s+(\\d{1,2}):(\\d{2})\\s*([AaPp][Mm])\\s+(\\S+)\\s+(\\S+)\\s*$",
    )
    private val LOOSE = Regex("^\\s*(?:\\d+\\s+)?[A-Z]{3,4}\\d{3}[A-Z]?\\s")
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    private fun minutes(h: Int, m: Int, ap: String): Int {
        val pm = ap.equals("pm", ignoreCase = true)
        return (h % 12 + if (pm) 12 else 0) * 60 + m
    }

    /** null = not a row of the table, empty = looked like one but could not be read. */
    fun parseLine(raw: String): ParsedExam? {
        val m = ROW.find(raw.replace('\u00A0', ' ')) ?: return null
        val g = m.groupValues
        val month = MONTHS.indexOf(g[4].lowercase()) + 1
        if (month == 0) return null
        val day = g[3].toInt()
        var year = g[5].toInt()
        if (year < 100) year += 2000
        if (day !in 1..31) return null
        val sh = g[6].toInt()
        val sm = g[7].toInt()
        val eh = g[9].toInt()
        val em = g[10].toInt()
        if (sh !in 1..12 || eh !in 1..12 || sm > 59 || em > 59) return null
        val start = minutes(sh, sm, g[8])
        val end = minutes(eh, em, g[11])
        if (end <= start) return null
        return ParsedExam(
            code = g[1].takeWhile { it.isLetter() } + " " + g[1].dropWhile { it.isLetter() },
            section = g[2].trim().replace(Regex("\\s+"), " "),
            date = "%04d-%02d-%02d".format(year, month, day),
            startMin = start,
            endMin = end,
            room = g[12],
            dept = g[13],
        )
    }

    private fun parseLines(lines: List<String>): ParsedExams {
        val exams = mutableListOf<ParsedExam>()
        var skipped = 0
        for (line in lines) {
            val parsed = parseLine(line)
            if (parsed != null) {
                exams.add(parsed)
            } else if (LOOSE.containsMatchIn(line) && Regex("\\d{1,2}-[A-Za-z]{3}-\\d{2,4}").containsMatchIn(line)) {
                skipped++
            }
        }
        return ParsedExams(exams, skipped)
    }

    fun parsePdf(bytes: ByteArray): ParsedExams {
        val texts = PDDocument.load(bytes).use { doc ->
            val plain = PDFTextStripper().getText(doc)
            val sorted = PDFTextStripper().apply { sortByPosition = true }.getText(doc)
            listOf(plain, sorted)
        }
        if (texts.all { it.isBlank() }) {
            return ParsedExams(emptyList(), 0, "This PDF has no readable text (it may be a scan). Upload the Excel version instead.")
        }
        // Use whichever reading order recognises more rows.
        return texts.map { parseLines(it.lines()) }.maxByOrNull { it.exams.size }!!
    }

    private val dateOut = DateTimeFormatter.ofPattern("dd-MMM-yy", Locale.ENGLISH)
    private val timeOut = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

    private fun cellText(cell: Cell?, formatter: DataFormatter): String {
        if (cell == null) return ""
        if (cell.cellType == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            val dt = cell.localDateTimeCellValue
            return if (dt.year < 1910) timeOut.format(dt) else dateOut.format(dt)
        }
        return formatter.formatCellValue(cell).trim()
    }

    fun parseExcel(bytes: ByteArray): ParsedExams {
        val formatter = DataFormatter()
        val lines = mutableListOf<String>()
        WorkbookFactory.create(ByteArrayInputStream(bytes)).use { wb ->
            for (sheet in wb) {
                for (row in sheet) {
                    val n = row.lastCellNum.toInt().coerceAtLeast(0)
                    lines.add((0 until n).joinToString(" ") { cellText(row.getCell(it), formatter) }.replace(Regex("\\s+"), " "))
                }
            }
        }
        return parseLines(lines)
    }
}
