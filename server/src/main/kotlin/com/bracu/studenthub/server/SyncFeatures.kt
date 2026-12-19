package com.bracu.studenthub.server

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update

/** Same table as Enrollments, but with the section column the student picked (so it follows them to a new phone). */
object EnrollmentSection : Table("enrollments") {
    val id = integer("enrollment_id")
    val userId = integer("user_id")
    val courseId = integer("course_id")
    val semester = varchar("semester", 50)
    val section = varchar("section", 40).nullable()
    override val primaryKey = PrimaryKey(id)
}

object NoticeTable : Table("notices") {
    val id = integer("notice_id").autoIncrement()
    val authorId = integer("author_id").nullable()
    val courseId = integer("course_id").nullable()
    val title = varchar("title", 120)
    val body = varchar("body", 2000)
    val pinned = bool("pinned")
    val postedAt = long("posted_at")
    override val primaryKey = PrimaryKey(id)
}

@Serializable data class SectionChoice(val courseId: Int, val section: String)
@Serializable data class SectionInput(val section: String)
@Serializable data class PinInput(val pinned: Boolean)

@Serializable
data class NoticeInput(
    val title: String,
    val body: String,
    val courseId: Int? = null,
    val pinned: Boolean = false,
)

@Serializable
data class NoticeDto(
    val id: Int,
    val title: String,
    val body: String,
    val courseCode: String? = null,
    val pinned: Boolean = false,
    val postedAt: Long = 0,
    val author: String = "",
)

private fun syncBad(message: String) = ApiException(HttpStatusCode.BadRequest, message)
private fun ApplicationCall.syncId(name: String): Int = parameters[name]?.toIntOrNull() ?: throw syncBad("Invalid $name")

fun Route.syncFeatureRoutes() {

    // ------------------------------------------------------------ section choice follows the account

    get("/me/sections") {
        val uid = call.userId()
        val list = AppDb.query {
            EnrollmentSection.selectAll()
                .where { (EnrollmentSection.userId eq uid) and (EnrollmentSection.semester eq Semesters.active()) }
                .mapNotNull { r -> r[EnrollmentSection.section]?.let { SectionChoice(r[EnrollmentSection.courseId], it) } }
        }
        call.respond(list)
    }

    put("/me/courses/{courseId}/section") {
        val uid = call.userId()
        val cid = call.syncId("courseId")
        val section = call.receive<SectionInput>().section.trim()
        if (section.isEmpty() || section.length > 40) throw syncBad("Invalid section")
        val n = AppDb.query {
            EnrollmentSection.update({
                (EnrollmentSection.userId eq uid) and (EnrollmentSection.courseId eq cid) and
                    (EnrollmentSection.semester eq Semesters.active())
            }) { it[EnrollmentSection.section] = section }
        }
        if (n == 0) throw ApiException(HttpStatusCode.NotFound, "Enroll in this course first")
        call.respond(FeatureOk())
    }

    // ------------------------------------------------------------ notices

    get("/notices") {
        val uid = call.userId()
        val admin = call.isAdmin()
        val list = AppDb.query {
            val enrolled = Enrollments.selectAll()
                .where { (Enrollments.userId eq uid) and (Enrollments.semester eq Semesters.active()) }
                .map { it[Enrollments.courseId] }
                .toSet()
            val codes = Courses.selectAll().associate { it[Courses.id] to it[Courses.code] }
            val users = Users.selectAll().associate { it[Users.id] to (it[Users.name]?.ifBlank { null } ?: it[Users.email].substringBefore('@')) }
            NoticeTable.selectAll()
                .orderBy(NoticeTable.id to SortOrder.DESC)
                .filter { admin || it[NoticeTable.courseId] == null || it[NoticeTable.courseId] in enrolled }
                .take(100)
                .map {
                    NoticeDto(
                        id = it[NoticeTable.id],
                        title = it[NoticeTable.title],
                        body = it[NoticeTable.body],
                        courseCode = it[NoticeTable.courseId]?.let { c -> codes[c] },
                        pinned = it[NoticeTable.pinned],
                        postedAt = it[NoticeTable.postedAt],
                        author = it[NoticeTable.authorId]?.let { a -> users[a] } ?: "Admin",
                    )
                }
        }
        call.respond(list.sortedWith(compareByDescending<NoticeDto> { it.pinned }.thenByDescending { it.postedAt }))
    }

    post("/admin/notices") {
        call.requireAdmin()
        val me = call.userId()
        val req = call.receive<NoticeInput>()
        val title = req.title.trim()
        val body = req.body.trim()
        if (title.length < 3 || title.length > 120) throw syncBad("Title must be 3 to 120 characters")
        if (body.length < 3 || body.length > 2000) throw syncBad("Message must be 3 to 2000 characters")
        AppDb.query {
            if (req.courseId != null && Courses.selectAll().where { Courses.id eq req.courseId }.count() == 0L) {
                throw syncBad("Unknown course")
            }
            NoticeTable.insert {
                it[NoticeTable.authorId] = me
                it[NoticeTable.courseId] = req.courseId
                it[NoticeTable.title] = title
                it[NoticeTable.body] = body
                it[NoticeTable.pinned] = req.pinned
                it[NoticeTable.postedAt] = System.currentTimeMillis()
            }
        }
        call.respond(FeatureOk())
    }

    post("/admin/notices/{id}/pin") {
        call.requireAdmin()
        val id = call.syncId("id")
        val req = call.receive<PinInput>()
        val n = AppDb.query { NoticeTable.update({ NoticeTable.id eq id }) { it[NoticeTable.pinned] = req.pinned } }
        if (n == 0) throw ApiException(HttpStatusCode.NotFound, "Notice not found")
        call.respond(FeatureOk())
    }

    delete("/admin/notices/{id}") {
        call.requireAdmin()
        val id = call.syncId("id")
        AppDb.query { NoticeTable.deleteWhere { NoticeTable.id eq id } }
        call.respond(FeatureOk())
    }
}
