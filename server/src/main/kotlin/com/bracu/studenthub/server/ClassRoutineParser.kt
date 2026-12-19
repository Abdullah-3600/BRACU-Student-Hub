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

data class ParsedClass(
    val code: String,
    val section: String,
    val day: Int, // ISO: Monday = 1 ... Sunday = 7
    val startMin: Int,
    val endMin: Int,
    val facultyName: String,
    val facultyAbbr: String,
    val room: String,
)

class ParsedClasses(val classes: List<ParsedClass>, val skipped: Int, val note: String? = null)

/**
 * Reads the class routine Excel sheet. It looks for a header row with these columns (any order, any extra columns):
 *   Course (code) | Section | Day | Start + End (or one Time range) | Faculty name | Faculty initial/abbreviation | Room
 * Day can be Sun, Mon... or the BRACU pairs ST, MW, RA (S=Sun, T=Tue, M=Mon, W=Wed, R=Thu, A=Sat, F=Fri).
 */
object ClassRoutineParser {
    private val TIME = Regex("(\\d{1,2})[:.](\\d{2})\\s*([AaPp][Mm])?\\s*(?:-|–|—|to|TO)\\s*(\\d{1,2})[:.](\\d{2})\\s*([AaPp][Mm])?")
    private val SINGLE = Regex("(\\d{1,2})[:.](\\d{2})\\s*([AaPp][Mm])?")
    private val DAY_NAME = Regex(
        "\\b(sat(?:urday)?|sun(?:day)?|mon(?:day)?|tue(?:s|sday)?|wed(?:nesday)?|thu(?:r|rs|rsday)?|fri(?:day)?)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val COURSE = Regex("\\b([A-Z]{3,4})\\s?(\\d{3}[A-Z]?)\\b")
    private val DAY_PAIR = Regex("\\b(ST|MW|RA)\\b")
    private val ROOM = Regex("\\b([A-Z0-9]{2,4}-\\d{1,3}[A-Z]?)\\b")
    private val SECTION = Regex("\\b(\\d{1,2})\\b")
    private val NOISE = setOf("LAB", "THEORY", "LECTURE", "CLASS", "ROOM", "SEC", "SECTION", "TBA")
    private val codeDay = mapOf('M' to 1, 'T' to 2, 'W' to 3, 'R' to 4, 'F' to 5, 'A' to 6, 'S' to 7)
    private val timeOut = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

    private fun nameToDay(name: String): Int? = when (name.lowercase().take(3)) {
        "mon" -> 1; "tue" -> 2; "wed" -> 3; "thu" -> 4; "fri" -> 5; "sat" -> 6; "sun" -> 7
        else -> null
    }

    fun normalizeCode(raw: String): String? {
        val m = Regex("^\\s*([A-Za-z]{3,4})\\s?(\\d{3}[A-Za-z]?)\\s*$").find(raw) ?: return null
        return m.groupValues[1].uppercase() + " " + m.groupValues[2].uppercase()
    }

    private fun minutes(h: Int, m: Int, ap: String?): Int {
        var hour = h
        when (ap?.lowercase()) {
            "pm" -> if (hour < 12) hour += 12
            "am" -> if (hour == 12) hour = 0
            else -> if (hour in 1..7) hour += 12 // bare "1:00" in a class routine means afternoon
        }
        return hour * 60 + m
    }

    private fun single(text: String): Int? {
        val t = SINGLE.find(text) ?: return null
        val h = t.groupValues[1].toInt()
        val m = t.groupValues[2].toInt()
        if (m > 59 || h > 24) return null
        return minutes(h, m, t.groupValues[3].ifEmpty { null })
    }

    private fun range(text: String): Pair<Int, Int>? {
        val t = TIME.find(text) ?: return null
        val g = t.groupValues
        val endAp = g[6].ifEmpty { null }
        val startAp = g[3].ifEmpty { null } ?: endAp
        val end = minutes(g[4].toInt(), g[5].toInt(), endAp)
        var start = minutes(g[1].toInt(), g[2].toInt(), startAp)
        if (start >= end) start = minutes(g[1].toInt(), g[2].toInt(), "am")
        return if (start < end) start to end else null
    }

    private fun days(text: String): Set<Int> {
        val names = DAY_NAME.findAll(text).mapNotNull { nameToDay(it.value) }.toSet()
        if (names.isNotEmpty()) return names
        val letters = text.trim().uppercase()
        if (letters.isNotEmpty() && letters.all { it in codeDay.keys || it == ' ' || it == ',' || it == '/' || it == '-' }) {
            return letters.mapNotNull { codeDay[it] }.toSet()
        }
        return emptySet()
    }

    private fun cellText(cell: Cell?, formatter: DataFormatter): String {
        if (cell == null) return ""
        if (cell.cellType == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            val dt = cell.localDateTimeCellValue
            if (dt.year < 1910) return timeOut.format(dt)
        }
        return formatter.formatCellValue(cell).trim()
    }

    private class Cols(
        val course: Int, val section: Int?, val day: Int, val start: Int?, val end: Int?,
        val time: Int?, val faculty: Int?, val abbr: Int?, val room: Int?,
    )

    private fun header(row: List<String>): Cols? {
        val lc = row.map { it.lowercase() }
        fun find(vararg keys: String): Int? = lc.indexOfFirst { c -> keys.any { c.contains(it) } }.takeIf { it >= 0 }
        val course = find("code") ?: find("course") ?: return null
        val day = find("day") ?: return null
        val start = find("start")
        val end = find("end")
        val time = if (start != null && end != null) null else find("time", "period")
        if (time == null && (start == null || end == null)) return null
        val abbr = find("abbr", "initial", "short")
        val faculty = lc.indices.firstOrNull { i ->
            i != abbr && i != course && listOf("faculty", "teacher", "instructor").any { lc[i].contains(it) }
        }
        return Cols(course, find("sec"), day, start, end, time, faculty, abbr, find("room"))
    }

    /**
     * One PDF line = one class: it needs a course code, a time range and a day (name or ST/MW/RA).
     * The room is a token like 09F-12C, the section a small number, the faculty initial the first
     * CAPITAL word of 2-6 letters left over. Returns null when the line has no course code.
     */
    fun parseLine(raw: String): List<ParsedClass>? {
        val line = raw.replace('\u00A0', ' ').trim()
        val course = COURSE.find(line) ?: return null
        val code = course.groupValues[1] + " " + course.groupValues[2]
        var rest = line.replaceRange(course.range, " ")
        val t = TIME.find(rest) ?: return emptyList()
        val span = range(t.value) ?: return emptyList()
        rest = rest.replaceRange(t.range, " ")

        var dayList = DAY_NAME.findAll(rest).mapNotNull { nameToDay(it.value) }.toSet()
        if (dayList.isNotEmpty()) {
            rest = DAY_NAME.replace(rest, " ")
        } else {
            val pair = DAY_PAIR.find(rest) ?: return emptyList()
            dayList = pair.value.mapNotNull { codeDay[it] }.toSet()
            rest = rest.replaceRange(pair.range, " ")
        }
        if (dayList.isEmpty()) return emptyList()

        val room = ROOM.find(rest)
        val roomText = room?.value ?: "TBA"
        if (room != null) rest = rest.replaceRange(room.range, " ")
        val section = SECTION.find(rest)
        val sectionText = section?.value ?: ""
        if (section != null) rest = rest.replaceRange(section.range, " ")

        val tokens = rest.split(Regex("[\\s,|;]+")).filter { it.isNotBlank() && it.uppercase() !in NOISE }
        val abbr = tokens.firstOrNull { it.matches(Regex("[A-Z]{2,6}")) } ?: ""
        val nameWords = tokens.filter { it != abbr && it.matches(Regex("[A-Za-z.]{2,}")) }
        val name = nameWords.joinToString(" ").takeIf { it.length >= 4 } ?: ""
        return dayList.map { ParsedClass(code, sectionText, it, span.first, span.second, name, abbr, roomText) }
    }

    fun parsePdf(bytes: ByteArray): ParsedClasses {
        val texts = PDDocument.load(bytes).use { doc ->
            val plain = PDFTextStripper().getText(doc)
            val sorted = PDFTextStripper().apply { sortByPosition = true }.getText(doc)
            listOf(plain, sorted)
        }
        if (texts.all { it.isBlank() }) {
            return ParsedClasses(emptyList(), 0, "This PDF has no readable text (it may be a scan). Upload the Excel version instead.")
        }
        val results = texts.map { text ->
            val out = mutableListOf<ParsedClass>()
            var skipped = 0
            for (line in text.lines()) {
                val parsed = parseLine(line) ?: continue
                if (parsed.isEmpty()) skipped++ else out.addAll(parsed)
            }
            ParsedClasses(out, skipped)
        }
        val best = results.maxByOrNull { it.classes.size }!!
        val note = if (best.classes.isEmpty()) {
            "No class lines recognised. Each line must contain a course code, day(s), a time range and the room. For a timetable grid, use the Excel upload."
        } else {
            null
        }
        return ParsedClasses(best.classes, best.skipped, note)
    }

    fun parseExcel(bytes: ByteArray): ParsedClasses {
        val formatter = DataFormatter()
        val out = mutableListOf<ParsedClass>()
        var skipped = 0
        var sawHeader = false
        WorkbookFactory.create(ByteArrayInputStream(bytes)).use { wb ->
            for (sheet in wb) {
                val rows: List<List<String>> = sheet.map { row ->
                    val n = row.lastCellNum.toInt().coerceAtLeast(0)
                    (0 until n).map { cellText(row.getCell(it), formatter) }
                }
                val headerIndex = rows.take(20).indexOfFirst { header(it) != null }
                if (headerIndex < 0) continue
                sawHeader = true
                val cols = header(rows[headerIndex])!!
                var lastCode: String? = null
                for (row in rows.drop(headerIndex + 1)) {
                    fun cell(i: Int?): String = if (i == null) "" else row.getOrNull(i).orEmpty()
                    if (row.all { it.isEmpty() }) continue
                    val own = normalizeCode(cell(cols.course))
                    if (own == null && cell(cols.course).isNotEmpty()) continue
                    val code = own ?: lastCode ?: continue
                    lastCode = code
                    val span: Pair<Int, Int>? = if (cols.time != null) {
                        range(cell(cols.time))
                    } else {
                        val s = single(cell(cols.start))
                        val e = single(cell(cols.end))
                        if (s != null && e != null && s < e) s to e else null
                    }
                    val d = days(cell(cols.day))
                    if (span == null || d.isEmpty()) {
                        skipped++
                        continue
                    }
                    val room = cell(cols.room).replace(Regex("\\s+"), " ").ifBlank { "TBA" }
                    d.forEach {
                        out.add(
                            ParsedClass(
                                code, cell(cols.section), it, span.first, span.second,
                                cell(cols.faculty), cell(cols.abbr).uppercase(), room,
                            ),
                        )
                    }
                }
            }
        }
        val note = if (!sawHeader) {
            "No header row found. The first rows must contain: Course, Section, Day, Start, End, Faculty, Initial, Room."
        } else {
            null
        }
        return ParsedClasses(out, skipped, note)
    }
}
