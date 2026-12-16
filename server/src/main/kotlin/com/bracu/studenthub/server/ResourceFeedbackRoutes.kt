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

object ResourceRatings : Table("resource_ratings") {
    val id = integer("rating_id").autoIncrement()
    val resourceId = integer("resource_id")
    val userId = integer("user_id")
    val rating = integer("rating")
    override val primaryKey = PrimaryKey(id)
}

object ResourceReports : Table("resource_reports") {
    val id = integer("report_id").autoIncrement()
    val resourceId = integer("resource_id")
    val userId = integer("user_id")
    val reason = varchar("reason", 200)
    val status = varchar("status", 20)
    override val primaryKey = PrimaryKey(id)
}

object MaterialRequests : Table("material_requests") {
    val id = integer("request_id").autoIncrement()
    val courseId = integer("course_id")
    val userId = integer("user_id")
    val description = varchar("description", 300)
    val status = varchar("status", 20)
    override val primaryKey = PrimaryKey(id)
}

object RequestVotes : Table("material_request_votes") {
    val requestId = integer("request_id")
    val userId = integer("user_id")
    override val primaryKey = PrimaryKey(requestId, userId)
}

@Serializable data class RatingInput(val rating: Int)
@Serializable data class ReportInput(val reason: String = "")
@Serializable data class RequestInput(val courseId: Int, val description: String)
@Serializable data class RequestStatusInput(val status: String)
@Serializable data class ResolveInput(val action: String)

@Serializable
data class MaterialRequestDto(
    val id: Int,
    val courseId: Int,
    val courseCode: String,
    val description: String,
    val status: String,
    val votes: Int,
    val iVoted: Boolean,
    val mine: Boolean,
)

@Serializable
data class AdminRequestDto(
    val id: Int,
    val courseCode: String,
    val description: String,
    val requester: String,
    val votes: Int,
    val status: String,
)

@Serializable
data class ReportGroupDto(
    val resourceId: Int,
    val title: String,
    val url: String,
    val courseCode: String,
    val reports: Int,
    val reasons: List<String>,
)

private fun badFb(message: String) = ApiException(HttpStatusCode.BadRequest, message)
private fun ApplicationCall.fbId(name: String): Int = parameters[name]?.toIntOrNull() ?: throw badFb("Invalid $name")

fun Route.feedbackRoutes() {

    // ---------------------------------------------------------------- ratings and reports

    put("/resources/{id}/rating") {
        val uid = call.userId()
        val rid = call.fbId("id")
        val req = call.receive<RatingInput>()
        if (req.rating !in 1..5) throw badFb("Rating must be between 1 and 5")
        AppDb.query {
            if (Resources.selectAll().where { Resources.id eq rid }.count() == 0L) {
                throw ApiException(HttpStatusCode.NotFound, "Resource not found")
            }
            val existing = ResourceRatings.selectAll()
                .where { (ResourceRatings.resourceId eq rid) and (ResourceRatings.userId eq uid) }
                .firstOrNull()
            if (existing == null) {
                ResourceRatings.insert {
                    it[ResourceRatings.resourceId] = rid
                    it[ResourceRatings.userId] = uid
                    it[ResourceRatings.rating] = req.rating
                }
            } else {
                ResourceRatings.update({ ResourceRatings.id eq existing[ResourceRatings.id] }) {
                    it[ResourceRatings.rating] = req.rating
                }
            }
        }
        call.respond(FeatureOk())
    }

    post("/resources/{id}/report") {
        val uid = call.userId()
        val rid = call.fbId("id")
        val req = call.receive<ReportInput>()
        val reason = req.reason.trim().take(200)
        AppDb.query {
            if (Resources.selectAll().where { Resources.id eq rid }.count() == 0L) {
                throw ApiException(HttpStatusCode.NotFound, "Resource not found")
            }
            val already = ResourceReports.selectAll()
                .where { (ResourceReports.resourceId eq rid) and (ResourceReports.userId eq uid) and (ResourceReports.status eq "open") }
                .count()
            if (already == 0L) {
                ResourceReports.insert {
                    it[ResourceReports.resourceId] = rid
                    it[ResourceReports.userId] = uid
                    it[ResourceReports.reason] = reason
                    it[ResourceReports.status] = "open"
                }
            }
        }
        call.respond(FeatureOk())
    }

    // ---------------------------------------------------------------- material requests

    get("/requests") {
        val uid = call.userId()
        val list = AppDb.query {
            val codes = Courses.selectAll().associate { it[Courses.id] to it[Courses.code] }
            val votes = RequestVotes.selectAll().toList().groupBy { it[RequestVotes.requestId] }
            MaterialRequests.selectAll()
                .orderBy(MaterialRequests.id to SortOrder.DESC)
                .filter { it[MaterialRequests.status] == "open" || it[MaterialRequests.userId] == uid }
                .map {
                    val v = votes[it[MaterialRequests.id]].orEmpty()
                    MaterialRequestDto(
                        id = it[MaterialRequests.id],
                        courseId = it[MaterialRequests.courseId],
                        courseCode = codes[it[MaterialRequests.courseId]] ?: "?",
                        description = it[MaterialRequests.description],
                        status = it[MaterialRequests.status],
                        votes = v.size,
                        iVoted = v.any { x -> x[RequestVotes.userId] == uid },
                        mine = it[MaterialRequests.userId] == uid,
                    )
                }
        }
        call.respond(list.sortedWith(compareByDescending<MaterialRequestDto> { it.status == "open" }.thenByDescending { it.votes }))
    }

    post("/requests") {
        val uid = call.userId()
        val req = call.receive<RequestInput>()
        val text = req.description.trim()
        if (text.length < 5) throw badFb("Describe the material you need (at least 5 characters)")
        if (text.length > 300) throw badFb("Description is too long (max 300 characters)")
        AppDb.query {
            if (Courses.selectAll().where { Courses.id eq req.courseId }.count() == 0L) throw badFb("Unknown course")
            val open = MaterialRequests.selectAll()
                .where { (MaterialRequests.userId eq uid) and (MaterialRequests.status eq "open") }
                .count()
            if (open >= 5L) throw badFb("You already have 5 open requests. Wait for them to be fulfilled or delete one.")
            MaterialRequests.insert {
                it[MaterialRequests.courseId] = req.courseId
                it[MaterialRequests.userId] = uid
                it[MaterialRequests.description] = text
                it[MaterialRequests.status] = "open"
            }
        }
        call.respond(FeatureOk())
    }

    post("/requests/{id}/vote") {
        val uid = call.userId()
        val id = call.fbId("id")
        AppDb.query {
            val exists = MaterialRequests.selectAll()
                .where { (MaterialRequests.id eq id) and (MaterialRequests.status eq "open") }
                .count() > 0L
            if (!exists) throw ApiException(HttpStatusCode.NotFound, "Request not found")
            val voted = RequestVotes.selectAll()
                .where { (RequestVotes.requestId eq id) and (RequestVotes.userId eq uid) }
                .count() > 0L
            if (voted) {
                RequestVotes.deleteWhere { (RequestVotes.requestId eq id) and (RequestVotes.userId eq uid) }
            } else {
                RequestVotes.insert {
                    it[RequestVotes.requestId] = id
                    it[RequestVotes.userId] = uid
                }
            }
        }
        call.respond(FeatureOk())
    }

    delete("/requests/{id}") {
        val uid = call.userId()
        val id = call.fbId("id")
        val n = AppDb.query {
            MaterialRequests.deleteWhere { (MaterialRequests.id eq id) and (MaterialRequests.userId eq uid) }
        }
        if (n == 0) throw ApiException(HttpStatusCode.NotFound, "Request not found")
        call.respond(FeatureOk())
    }

    // ---------------------------------------------------------------- admin

    get("/admin/requests") {
        call.requireAdmin()
        val list = AppDb.query {
            val codes = Courses.selectAll().associate { it[Courses.id] to it[Courses.code] }
            val users = Users.selectAll().associate { it[Users.id] to (it[Users.name]?.ifBlank { null } ?: it[Users.email]) }
            val votes = RequestVotes.selectAll().toList().groupBy { it[RequestVotes.requestId] }
            MaterialRequests.selectAll()
                .where { MaterialRequests.status eq "open" }
                .map {
                    AdminRequestDto(
                        id = it[MaterialRequests.id],
                        courseCode = codes[it[MaterialRequests.courseId]] ?: "?",
                        description = it[MaterialRequests.description],
                        requester = users[it[MaterialRequests.userId]] ?: "",
                        votes = votes[it[MaterialRequests.id]].orEmpty().size,
                        status = it[MaterialRequests.status],
                    )
                }
        }
        call.respond(list.sortedByDescending { it.votes })
    }

    post("/admin/requests/{id}/status") {
        call.requireAdmin()
        val id = call.fbId("id")
        val req = call.receive<RequestStatusInput>()
        if (req.status !in setOf("open", "fulfilled", "rejected")) throw badFb("Invalid status")
        val n = AppDb.query {
            MaterialRequests.update({ MaterialRequests.id eq id }) { it[MaterialRequests.status] = req.status }
        }
        if (n == 0) throw ApiException(HttpStatusCode.NotFound, "Request not found")
        call.respond(FeatureOk())
    }

    get("/admin/reports") {
        call.requireAdmin()
        val groups = AppDb.query {
            val open = ResourceReports.selectAll().where { ResourceReports.status eq "open" }.toList()
                .groupBy { it[ResourceReports.resourceId] }
            val codes = Courses.selectAll().associate { it[Courses.id] to it[Courses.code] }
            Resources.selectAll().toList().filter { it[Resources.id] in open.keys }.map { r ->
                val reports = open[r[Resources.id]].orEmpty()
                ReportGroupDto(
                    resourceId = r[Resources.id],
                    title = r[Resources.title],
                    url = r[Resources.fileUrl],
                    courseCode = codes[r[Resources.courseId]] ?: "?",
                    reports = reports.size,
                    reasons = reports.map { it[ResourceReports.reason] }.filter { it.isNotBlank() }.take(3),
                )
            }
        }
        call.respond(groups.sortedByDescending { it.reports })
    }

    post("/admin/reports/resource/{id}/resolve") {
        call.requireAdmin()
        val rid = call.fbId("id")
        val req = call.receive<ResolveInput>()
        AppDb.query {
            when (req.action) {
                "dismiss" -> ResourceReports.update({ (ResourceReports.resourceId eq rid) and (ResourceReports.status eq "open") }) {
                    it[ResourceReports.status] = "resolved"
                }
                "remove" -> Resources.deleteWhere { Resources.id eq rid } // ratings and reports cascade
                else -> throw badFb("Invalid action")
            }
        }
        call.respond(FeatureOk())
    }
}
