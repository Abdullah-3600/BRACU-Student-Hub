package com.bracu.studenthub.server

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.batchInsert
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.selectAll

object ExamSlots : Table("exam_slots") {
    val id = integer("slot_id").autoIncrement()
    val courseId = integer("course_id")
    val semester = varchar("semester", 50)
    val kind = varchar("exam_kind", 10)
    val section = varchar("section", 40)
    val examDate = varchar("exam_date", 10)
    val startMin = integer("start_min")
    val endMin = integer("end_min")
    val room = varchar("room", 50)
    val dept = varchar("dept", 50).nullable()
    override val primaryKey = PrimaryKey(id)
}

@Serializable
data class ExamSlotDto(
    val id: Int,
    val courseId: Int,
    val courseCode: String,
    val courseName: String,
    val kind: String,
    val section: String,
    val date: String,
    val startMin: Int,
    val endMin: Int,
    val room: String,
)

@Serializable
data class ExamPreview(
    val applied: Boolean,
    val kind: String,
    val exams: Int,
    val courses: Int,
    val newCourseCount: Int = 0,
    val newCourses: List<String> = emptyList(),
    val skipped: Int = 0,
    val firstDate: String? = null,
    val lastDate: String? = null,
    val sample: List<String> = emptyList(),
    val note: String? = null,
)

@Serializable
data class ExamSummary(
    val semester: String = "",
    val kind: String,
    val exams: Int,
    val courses: Int,
    val firstDate: String? = null,
    val lastDate: String? = null,
)

private const val MAX_EXAM_UPLOAD_BYTES = 5 * 1024 * 1024
private fun hhmm(m: Int) = "%02d:%02d".format(m / 60, m % 60)

fun Route.examRoutes() {

    // Student: exam slots for the courses I am enrolled in (all sections; the app picks the right one).
    get("/me/exams") {
        val uid = call.userId()
        val exams = AppDb.query {
            val enrolled = Enrollments.selectAll()
                .where { (Enrollments.userId eq uid) and (Enrollments.semester eq Semesters.active()) }
                .map { it[Enrollments.courseId] }
                .toSet()
            val courses = Courses.selectAll().associate { it[Courses.id] to (it[Courses.code] to it[Courses.name]) }
            ExamSlots.selectAll()
                .where { ExamSlots.semester eq Semesters.active() }
                .orderBy(ExamSlots.examDate to SortOrder.ASC, ExamSlots.startMin to SortOrder.ASC)
                .filter { it[ExamSlots.courseId] in enrolled }
                .map {
                    val c = courses[it[ExamSlots.courseId]]
                    ExamSlotDto(
                        id = it[ExamSlots.id],
                        courseId = it[ExamSlots.courseId],
                        courseCode = c?.first ?: "?",
                        courseName = c?.second ?: "",
                        kind = it[ExamSlots.kind],
                        section = it[ExamSlots.section],
                        date = it[ExamSlots.examDate],
                        startMin = it[ExamSlots.startMin],
                        endMin = it[ExamSlots.endMin],
                        room = it[ExamSlots.room],
                    )
                }
        }
        call.respond(exams)
    }

    get("/admin/exams/summary") {
        call.requireAdmin()
        val summary = AppDb.query {
            val rows = ExamSlots.selectAll().where { ExamSlots.semester eq Semesters.active() }.toList()
            listOf("mid", "final").map { kind ->
                val k = rows.filter { it[ExamSlots.kind] == kind }
                val dates = k.map { it[ExamSlots.examDate] }
                ExamSummary(Semesters.active(), kind, k.size, k.map { it[ExamSlots.courseId] }.distinct().size, dates.minOrNull(), dates.maxOrNull())
            }
        }
        call.respond(summary)
    }

    // Admin: body = raw file bytes. apply=false only previews; apply=true replaces that exam kind's schedule.
    post("/admin/exams/upload") {
        call.requireAdmin()
        val type = call.request.queryParameters["type"]?.lowercase().orEmpty()
        val kind = call.request.queryParameters["kind"]?.lowercase().orEmpty()
        val apply = call.request.queryParameters["apply"] == "true"
        if (type !in setOf("pdf", "xlsx", "xls")) {
            throw ApiException(HttpStatusCode.BadRequest, "Upload a PDF or Excel (.xlsx / .xls) file")
        }
        if (kind !in setOf("mid", "final")) throw ApiException(HttpStatusCode.BadRequest, "Choose Mid-Term or Final")
        val bytes = call.receive<ByteArray>()
        if (bytes.isEmpty()) throw ApiException(HttpStatusCode.BadRequest, "The file is empty")
        if (bytes.size > MAX_EXAM_UPLOAD_BYTES) throw ApiException(HttpStatusCode.BadRequest, "File is too large (max 5 MB)")

        val parsed = try {
            withContext(Dispatchers.IO) { if (type == "pdf") ExamParser.parsePdf(bytes) else ExamParser.parseExcel(bytes) }
        } catch (e: Exception) {
            throw ApiException(HttpStatusCode.BadRequest, "Could not read this file. Make sure it is a valid PDF or Excel file.")
        }

        val exams = parsed.exams.distinct()
        val preview = AppDb.query {
            val existing = Courses.selectAll().associate { it[Courses.code].trim().uppercase() to it[Courses.id] }.toMutableMap()
            val codes = exams.map { it.code }.distinct()
            val newCodes = codes.filter { it !in existing }
            if (apply && exams.isNotEmpty()) {
                val deptByCode = exams.groupBy { it.code }.mapValues { e -> e.value.first().dept }
                if (newCodes.isNotEmpty()) {
                    Courses.batchInsert(newCodes, shouldReturnGeneratedValues = false) { code ->
                        this[Courses.code] = code
                        this[Courses.name] = code
                        this[Courses.department] = deptByCode[code]
                    }
                    Courses.selectAll().forEach { existing[it[Courses.code].trim().uppercase()] = it[Courses.id] }
                }
                ExamSlots.deleteWhere { (ExamSlots.semester eq Semesters.active()) and (ExamSlots.kind eq kind) }
                exams.chunked(400).forEach { chunk ->
                    ExamSlots.batchInsert(chunk, shouldReturnGeneratedValues = false) { e ->
                        this[ExamSlots.courseId] = existing.getValue(e.code)
                        this[ExamSlots.semester] = Semesters.active()
                        this[ExamSlots.kind] = kind
                        this[ExamSlots.section] = e.section.take(40)
                        this[ExamSlots.examDate] = e.date
                        this[ExamSlots.startMin] = e.startMin
                        this[ExamSlots.endMin] = e.endMin
                        this[ExamSlots.room] = e.room.take(50)
                        this[ExamSlots.dept] = e.dept.take(50)
                    }
                }
            }
            val dates = exams.map { it.date }
            ExamPreview(
                applied = apply && exams.isNotEmpty(),
                kind = kind,
                exams = exams.size,
                courses = codes.size,
                newCourseCount = newCodes.size,
                newCourses = newCodes.take(15),
                skipped = parsed.skipped,
                firstDate = dates.minOrNull(),
                lastDate = dates.maxOrNull(),
                sample = exams.take(6).map {
                    "${it.code} sec ${it.section} • ${it.date} ${hhmm(it.startMin)}-${hhmm(it.endMin)} • ${it.room}"
                },
                note = parsed.note,
            )
        }
        call.respond(preview)
    }
}
