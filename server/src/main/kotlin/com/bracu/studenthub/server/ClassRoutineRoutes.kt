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
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update

object RoomTable : Table("rooms") {
    val id = integer("room_id").autoIncrement()
    val code = varchar("code", 50)
    override val primaryKey = PrimaryKey(id)
}

/** One weekly class: linked to a course, a faculty member and a room (all real rows in their own tables). */
object ClassSlots : Table("class_slots") {
    val id = integer("slot_id").autoIncrement()
    val courseId = integer("course_id")
    val facultyId = integer("faculty_id").nullable()
    val roomId = integer("room_id").nullable()
    val semester = varchar("semester", 50)
    val section = varchar("section", 20)
    val day = integer("day_of_week")
    val startMin = integer("start_min")
    val endMin = integer("end_min")
    override val primaryKey = PrimaryKey(id)
}

@Serializable
data class ClassSlotDto(
    val id: Int,
    val courseId: Int,
    val courseCode: String,
    val courseName: String,
    val section: String,
    val day: Int,
    val startMin: Int,
    val endMin: Int,
    val room: String,
    val facultyId: Int? = null,
    val facultyName: String = "",
    val facultyAbbr: String = "",
)

@Serializable
data class RoutinePreview(
    val applied: Boolean,
    val classes: Int,
    val courses: Int,
    val faculty: Int,
    val rooms: Int,
    val newCourses: Int = 0,
    val newFaculty: Int = 0,
    val newRooms: Int = 0,
    val skipped: Int = 0,
    val sample: List<String> = emptyList(),
    val note: String? = null,
)

@Serializable
data class RoutineSummary(val semester: String, val classes: Int, val courses: Int, val faculty: Int, val rooms: Int)

private val dayShort = mapOf(1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu", 5 to "Fri", 6 to "Sat", 7 to "Sun")
private fun hhmm(m: Int) = "%02d:%02d".format(m / 60, m % 60)

fun Route.classRoutineRoutes() {

    // Student: every class slot of the courses I am enrolled in (the app filters to my section).
    get("/me/routine") {
        val uid = call.userId()
        val slots = AppDb.query {
            val semester = Semesters.active()
            val enrolled = Enrollments.selectAll()
                .where { (Enrollments.userId eq uid) and (Enrollments.semester eq semester) }
                .map { it[Enrollments.courseId] }
                .toSet()
            val courses = Courses.selectAll().associate { it[Courses.id] to (it[Courses.code] to it[Courses.name]) }
            val faculty = FacultyTable.selectAll().associate { it[FacultyTable.id] to (it[FacultyTable.name] to (it[FacultyTable.abbreviation] ?: "")) }
            val rooms = RoomTable.selectAll().associate { it[RoomTable.id] to it[RoomTable.code] }
            ClassSlots.selectAll()
                .where { ClassSlots.semester eq semester }
                .orderBy(ClassSlots.day to SortOrder.ASC, ClassSlots.startMin to SortOrder.ASC)
                .filter { it[ClassSlots.courseId] in enrolled }
                .map {
                    val c = courses[it[ClassSlots.courseId]]
                    val f = it[ClassSlots.facultyId]?.let { fid -> faculty[fid] }
                    ClassSlotDto(
                        id = it[ClassSlots.id],
                        courseId = it[ClassSlots.courseId],
                        courseCode = c?.first ?: "?",
                        courseName = c?.second ?: "",
                        section = it[ClassSlots.section],
                        day = it[ClassSlots.day],
                        startMin = it[ClassSlots.startMin],
                        endMin = it[ClassSlots.endMin],
                        room = it[ClassSlots.roomId]?.let { rid -> rooms[rid] } ?: "TBA",
                        facultyId = it[ClassSlots.facultyId],
                        facultyName = f?.first ?: "",
                        facultyAbbr = f?.second ?: "",
                    )
                }
        }
        call.respond(slots)
    }

    get("/admin/routine/summary") {
        call.requireAdmin()
        val summary = AppDb.query {
            val semester = Semesters.active()
            val rows = ClassSlots.selectAll().where { ClassSlots.semester eq semester }.toList()
            RoutineSummary(
                semester,
                rows.size,
                rows.map { it[ClassSlots.courseId] }.distinct().size,
                rows.mapNotNull { it[ClassSlots.facultyId] }.distinct().size,
                rows.mapNotNull { it[ClassSlots.roomId] }.distinct().size,
            )
        }
        call.respond(summary)
    }

    // Admin: body = raw Excel bytes. apply=false only previews; apply=true replaces the routine of the active semester.
    post("/admin/routine/upload") {
        call.requireAdmin()
        val type = call.request.queryParameters["type"]?.lowercase().orEmpty()
        val apply = call.request.queryParameters["apply"] == "true"
        if (type !in setOf("pdf", "xlsx", "xls")) throw ApiException(HttpStatusCode.BadRequest, "Upload a PDF or Excel (.xlsx / .xls) file")
        val bytes = call.receive<ByteArray>()
        if (bytes.isEmpty()) throw ApiException(HttpStatusCode.BadRequest, "The file is empty")
        if (bytes.size > 5 * 1024 * 1024) throw ApiException(HttpStatusCode.BadRequest, "File is too large (max 5 MB)")

        val parsed = try {
            withContext(Dispatchers.IO) { if (type == "pdf") ClassRoutineParser.parsePdf(bytes) else ClassRoutineParser.parseExcel(bytes) }
        } catch (e: Exception) {
            throw ApiException(HttpStatusCode.BadRequest, "Could not read this file. Make sure it is a valid PDF or Excel file.")
        }
        val classes = parsed.classes.distinct()

        val preview = AppDb.query {
            val semester = Semesters.active()
            val courseIds = Courses.selectAll().associate { it[Courses.code].trim().uppercase() to it[Courses.id] }.toMutableMap()
            val codes = classes.map { it.code }.distinct()
            val newCodes = codes.filter { it !in courseIds }

            val facByAbbr = mutableMapOf<String, Int>()
            val facByName = mutableMapOf<String, Int>()
            val facAbbrOf = mutableMapOf<Int, String?>()
            FacultyTable.selectAll().forEach {
                val id = it[FacultyTable.id]
                it[FacultyTable.abbreviation]?.takeIf { a -> a.isNotBlank() }?.let { a -> facByAbbr[a.uppercase()] = id }
                facByName[it[FacultyTable.name].trim().lowercase()] = id
                facAbbrOf[id] = it[FacultyTable.abbreviation]
            }
            val people = classes
                .filter { it.facultyName.isNotBlank() || it.facultyAbbr.isNotBlank() }
                .distinctBy { it.facultyAbbr.ifBlank { it.facultyName.lowercase() } }
            fun findFaculty(c: ParsedClass): Int? =
                (if (c.facultyAbbr.isNotBlank()) facByAbbr[c.facultyAbbr] else null)
                    ?: (if (c.facultyName.isNotBlank()) facByName[c.facultyName.trim().lowercase()] else null)
            val newPeople = people.filter { findFaculty(it) == null }

            val roomIds = RoomTable.selectAll().associate { it[RoomTable.code].trim().uppercase() to it[RoomTable.id] }.toMutableMap()
            val roomCodes = classes.map { it.room.trim().uppercase() }.distinct()
            val newRooms = roomCodes.filter { it !in roomIds }

            if (apply && classes.isNotEmpty()) {
                if (newCodes.isNotEmpty()) {
                    Courses.batchInsert(newCodes, shouldReturnGeneratedValues = false) { code ->
                        this[Courses.code] = code
                        this[Courses.name] = code
                        this[Courses.department] = code.substringBefore(' ')
                    }
                    Courses.selectAll().forEach { courseIds[it[Courses.code].trim().uppercase()] = it[Courses.id] }
                }
                people.forEach { c ->
                    val existing = findFaculty(c)
                    if (existing == null) {
                        val newId = FacultyTable.insert {
                            it[FacultyTable.name] = c.facultyName.ifBlank { c.facultyAbbr }
                            it[FacultyTable.department] = c.code.substringBefore(' ')
                            it[FacultyTable.abbreviation] = c.facultyAbbr.ifBlank { null }
                        } get FacultyTable.id
                        if (c.facultyAbbr.isNotBlank()) facByAbbr[c.facultyAbbr] = newId
                        if (c.facultyName.isNotBlank()) facByName[c.facultyName.trim().lowercase()] = newId
                    } else if (c.facultyAbbr.isNotBlank() && facAbbrOf[existing].isNullOrBlank()) {
                        FacultyTable.update({ FacultyTable.id eq existing }) { it[FacultyTable.abbreviation] = c.facultyAbbr }
                        facByAbbr[c.facultyAbbr] = existing
                    }
                }
                if (newRooms.isNotEmpty()) {
                    RoomTable.batchInsert(newRooms, shouldReturnGeneratedValues = false) { code -> this[RoomTable.code] = code }
                    RoomTable.selectAll().forEach { roomIds[it[RoomTable.code].trim().uppercase()] = it[RoomTable.id] }
                }
                ClassSlots.deleteWhere { ClassSlots.semester eq semester }
                classes.chunked(400).forEach { chunk ->
                    ClassSlots.batchInsert(chunk, shouldReturnGeneratedValues = false) { c ->
                        this[ClassSlots.courseId] = courseIds.getValue(c.code)
                        this[ClassSlots.facultyId] = findFaculty(c)
                        this[ClassSlots.roomId] = roomIds[c.room.trim().uppercase()]
                        this[ClassSlots.semester] = semester
                        this[ClassSlots.section] = c.section.take(20)
                        this[ClassSlots.day] = c.day
                        this[ClassSlots.startMin] = c.startMin
                        this[ClassSlots.endMin] = c.endMin
                    }
                }
            }
            RoutinePreview(
                applied = apply && classes.isNotEmpty(),
                classes = classes.size,
                courses = codes.size,
                faculty = people.size,
                rooms = roomCodes.size,
                newCourses = newCodes.size,
                newFaculty = newPeople.size,
                newRooms = newRooms.size,
                skipped = parsed.skipped,
                sample = classes.take(6).map {
                    "${it.code} sec ${it.section} • ${dayShort[it.day]} ${hhmm(it.startMin)}-${hhmm(it.endMin)} • ${it.room}" +
                        if (it.facultyAbbr.isNotBlank()) " • ${it.facultyAbbr}" else ""
                },
                note = parsed.note,
            )
        }
        call.respond(preview)
    }
}
