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
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import java.time.LocalDate
import java.time.ZoneId

object StudyGroups : Table("study_groups") {
    val id = integer("group_id").autoIncrement()
    val courseId = integer("course_id")
    val creatorId = integer("creator_id")
    val semester = varchar("semester", 50)
    val title = varchar("title", 120)
    val meetDate = varchar("meet_date", 10)
    val startMin = integer("start_min")
    val place = varchar("place", 100)
    val maxMembers = integer("max_members")
    val contact = varchar("contact", 100)
    override val primaryKey = PrimaryKey(id)
}

object StudyGroupMembers : Table("study_group_members") {
    val groupId = integer("group_id")
    val userId = integer("user_id")
    override val primaryKey = PrimaryKey(groupId, userId)
}

@Serializable
data class StudyGroupInput(
    val courseId: Int,
    val title: String,
    val date: String,
    val startMin: Int,
    val place: String,
    val maxMembers: Int = 6,
    val contact: String,
)

/** contact and memberNames are only filled in for members of the group (and admins). */
@Serializable
data class StudyGroupDto(
    val id: Int,
    val courseId: Int,
    val courseCode: String,
    val title: String,
    val date: String,
    val startMin: Int,
    val place: String,
    val members: Int,
    val maxMembers: Int,
    val joined: Boolean,
    val mine: Boolean,
    val creator: String = "",
    val contact: String? = null,
    val memberNames: List<String> = emptyList(),
)

private fun sgBad(message: String) = ApiException(HttpStatusCode.BadRequest, message)
private fun ApplicationCall.sgId(): Int = parameters["id"]?.toIntOrNull() ?: throw sgBad("Invalid id")
private fun today(): LocalDate = LocalDate.now(ZoneId.of("Asia/Dhaka"))

fun Route.studyGroupRoutes() {

    // Students see groups of the courses they are enrolled in (this semester) plus groups they joined.
    // Admins see every upcoming group so they can remove inappropriate ones.
    get("/study-groups") {
        val uid = call.userId()
        val admin = call.isAdmin()
        val todayIso = today().toString()
        val list = AppDb.query {
            val semester = Semesters.active()
            val enrolled = Enrollments.selectAll()
                .where { (Enrollments.userId eq uid) and (Enrollments.semester eq semester) }
                .map { it[Enrollments.courseId] }
                .toSet()
            val codes = Courses.selectAll().associate { it[Courses.id] to it[Courses.code] }
            val users = Users.selectAll().associate { it[Users.id] to (it[Users.name]?.ifBlank { null } ?: it[Users.email].substringBefore('@')) }
            val members = StudyGroupMembers.selectAll().toList().groupBy { it[StudyGroupMembers.groupId] }
            StudyGroups.selectAll()
                .where { StudyGroups.semester eq semester }
                .orderBy(StudyGroups.meetDate to SortOrder.ASC, StudyGroups.startMin to SortOrder.ASC)
                .filter { it[StudyGroups.meetDate] >= todayIso }
                .mapNotNull { g ->
                    val gid = g[StudyGroups.id]
                    val ms = members[gid].orEmpty().map { it[StudyGroupMembers.userId] }
                    val joined = uid in ms
                    if (!admin && !joined && g[StudyGroups.courseId] !in enrolled) {
                        null
                    } else {
                        val see = joined || admin
                        StudyGroupDto(
                            id = gid,
                            courseId = g[StudyGroups.courseId],
                            courseCode = codes[g[StudyGroups.courseId]] ?: "?",
                            title = g[StudyGroups.title],
                            date = g[StudyGroups.meetDate],
                            startMin = g[StudyGroups.startMin],
                            place = g[StudyGroups.place],
                            members = ms.size,
                            maxMembers = g[StudyGroups.maxMembers],
                            joined = joined,
                            mine = g[StudyGroups.creatorId] == uid,
                            creator = users[g[StudyGroups.creatorId]] ?: "",
                            contact = if (see) g[StudyGroups.contact] else null,
                            memberNames = if (see) ms.mapNotNull { users[it] } else emptyList(),
                        )
                    }
                }
        }
        call.respond(list)
    }

    post("/study-groups") {
        val uid = call.userId()
        if (call.isAdmin()) throw sgBad("Only students can start study groups")
        val req = call.receive<StudyGroupInput>()
        val title = req.title.trim()
        val place = req.place.trim()
        val contact = req.contact.trim()
        if (title.length < 5 || title.length > 120) throw sgBad("Describe the group in 5 to 120 characters")
        if (place.length < 2 || place.length > 100) throw sgBad("Enter where you will meet")
        if (contact.length < 3 || contact.length > 100) throw sgBad("Enter how members can reach you (phone, WhatsApp, Messenger)")
        if (req.maxMembers !in 2..30) throw sgBad("Group size must be between 2 and 30")
        if (req.startMin !in 0..1439) throw sgBad("Invalid time")
        val date = try { LocalDate.parse(req.date) } catch (e: Exception) { throw sgBad("Invalid date") }
        if (date.isBefore(today()) || date.isAfter(today().plusDays(120))) throw sgBad("Pick a date within the next 120 days")
        AppDb.query {
            val semester = Semesters.active()
            val enrolled = Enrollments.selectAll()
                .where { (Enrollments.userId eq uid) and (Enrollments.courseId eq req.courseId) and (Enrollments.semester eq semester) }
                .count() > 0L
            if (!enrolled) throw sgBad("You can only start a group for a course you are enrolled in")
            val myOpen = StudyGroups.selectAll()
                .where { (StudyGroups.creatorId eq uid) and (StudyGroups.semester eq semester) }
                .filter { it[StudyGroups.meetDate] >= today().toString() }
                .size
            if (myOpen >= 3) throw sgBad("You already have 3 upcoming groups. Delete one first.")
            val gid = StudyGroups.insert {
                it[StudyGroups.courseId] = req.courseId
                it[StudyGroups.creatorId] = uid
                it[StudyGroups.semester] = semester
                it[StudyGroups.title] = title
                it[StudyGroups.meetDate] = date.toString()
                it[StudyGroups.startMin] = req.startMin
                it[StudyGroups.place] = place
                it[StudyGroups.maxMembers] = req.maxMembers
                it[StudyGroups.contact] = contact
            } get StudyGroups.id
            StudyGroupMembers.insert {
                it[StudyGroupMembers.groupId] = gid
                it[StudyGroupMembers.userId] = uid
            }
        }
        call.respond(FeatureOk())
    }

    post("/study-groups/{id}/join") {
        val uid = call.userId()
        if (call.isAdmin()) throw sgBad("Only students can join study groups")
        val gid = call.sgId()
        AppDb.query {
            val g = StudyGroups.selectAll().where { StudyGroups.id eq gid }.singleOrNull()
                ?: throw ApiException(HttpStatusCode.NotFound, "Group not found")
            if (g[StudyGroups.meetDate] < today().toString()) throw sgBad("This study group has already met")
            val enrolled = Enrollments.selectAll()
                .where { (Enrollments.userId eq uid) and (Enrollments.courseId eq g[StudyGroups.courseId]) and (Enrollments.semester eq g[StudyGroups.semester]) }
                .count() > 0L
            if (!enrolled) throw sgBad("Only students enrolled in this course can join")
            val ms = StudyGroupMembers.selectAll().where { StudyGroupMembers.groupId eq gid }.toList()
            if (ms.any { it[StudyGroupMembers.userId] == uid }) return@query
            if (ms.size >= g[StudyGroups.maxMembers]) throw sgBad("This group is full")
            StudyGroupMembers.insert {
                it[StudyGroupMembers.groupId] = gid
                it[StudyGroupMembers.userId] = uid
            }
        }
        call.respond(FeatureOk())
    }

    post("/study-groups/{id}/leave") {
        val uid = call.userId()
        val gid = call.sgId()
        AppDb.query {
            val g = StudyGroups.selectAll().where { StudyGroups.id eq gid }.singleOrNull()
                ?: throw ApiException(HttpStatusCode.NotFound, "Group not found")
            if (g[StudyGroups.creatorId] == uid) throw sgBad("You started this group. Delete it instead of leaving.")
            StudyGroupMembers.deleteWhere { (StudyGroupMembers.groupId eq gid) and (StudyGroupMembers.userId eq uid) }
        }
        call.respond(FeatureOk())
    }

    delete("/study-groups/{id}") {
        val uid = call.userId()
        val admin = call.isAdmin()
        val gid = call.sgId()
        AppDb.query {
            val g = StudyGroups.selectAll().where { StudyGroups.id eq gid }.singleOrNull()
                ?: throw ApiException(HttpStatusCode.NotFound, "Group not found")
            if (!admin && g[StudyGroups.creatorId] != uid) throw ApiException(HttpStatusCode.Forbidden, "Only the creator can delete this group")
            StudyGroups.deleteWhere { StudyGroups.id eq gid }
        }
        call.respond(FeatureOk())
    }
}
