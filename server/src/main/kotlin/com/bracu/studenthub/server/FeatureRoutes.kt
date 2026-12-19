package com.bracu.studenthub.server

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.neq
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import org.mindrot.jbcrypt.BCrypt
import java.math.BigDecimal
import java.net.URI
import java.security.SecureRandom

// ---- small helpers, private to this file so they cannot clash with existing ones ----

private fun ApplicationCall.fUid(): Int =
    principal<JWTPrincipal>()?.payload?.getClaim("userId")?.asInt()
        ?: throw ApiException(HttpStatusCode.Unauthorized, "Please sign in again")

private fun ApplicationCall.fRole(): String =
    principal<JWTPrincipal>()?.payload?.getClaim("role")?.asString() ?: ""

private fun ApplicationCall.fAdminOnly() {
    if (fRole() != "admin") throw ApiException(HttpStatusCode.Forbidden, "Admin access required")
}

private fun fBad(message: String) = ApiException(HttpStatusCode.BadRequest, message)
private fun fNotFound(message: String) = ApiException(HttpStatusCode.NotFound, message)

private fun ApplicationCall.fIntParam(name: String): Int =
    parameters[name]?.toIntOrNull() ?: throw fBad("Invalid $name")

private val resourceTypes = setOf("lecture_slide", "lab_material", "past_question", "other")

private fun checkHttps(url: String): String {
    val clean = url.trim()
    val uri = try { URI(clean) } catch (e: Exception) { throw fBad("Link must be a valid https:// URL") }
    if (uri.scheme?.lowercase() != "https" || uri.host.isNullOrBlank()) {
        throw fBad("Link must be a valid https:// URL")
    }
    return clean
}

private fun randomPassword(): String {
    val alphabet = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    val random = SecureRandom()
    return (1..10).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
}

private fun cardOf(f: ResultRow, approved: List<ResultRow>, mineStatus: String?): FacultyCard {
    val ratings = approved.map { it[FacultyReviewTable.rating] }
    val avg = if (ratings.isEmpty()) null else Math.round(ratings.average() * 10) / 10.0
    return FacultyCard(
        id = f[FacultyTable.id],
        name = f[FacultyTable.name],
        department = f[FacultyTable.department],
        avgRating = avg,
        reviewCount = ratings.size,
        myStatus = mineStatus,
        abbreviation = f[FacultyTable.abbreviation],
    )
}

private fun reviewOf(r: ResultRow) = FacultyReview(
    id = r[FacultyReviewTable.id],
    reviewer = "USER",
    rating = r[FacultyReviewTable.rating],
    comment = r[FacultyReviewTable.comment] ?: "",
    status = r[FacultyReviewTable.status],
)

/** Wire this inside authenticate("auth-jwt") { ... } next to adminRoutes(). */
fun Route.featureRoutes() {

    // =====================================================================
    // Faculty Reviews (students)
    // =====================================================================

    get("/faculty") {
        val uid = call.fUid()
        val q = call.request.queryParameters["q"]?.trim()?.lowercase().orEmpty()
        val cards = AppDb.query {
            val approved = FacultyReviewTable.selectAll()
                .where { FacultyReviewTable.status eq "approved" }
                .toList()
                .groupBy { it[FacultyReviewTable.facultyId] }
            val mine = FacultyReviewTable.selectAll()
                .where { FacultyReviewTable.userId eq uid }
                .associate { it[FacultyReviewTable.facultyId] to it[FacultyReviewTable.status] }
            FacultyTable.selectAll()
                .orderBy(FacultyTable.name to SortOrder.ASC)
                .map { row ->
                    val fid = row[FacultyTable.id]
                    cardOf(row, approved[fid].orEmpty(), mine[fid])
                }
        }
        call.respond(
            if (q.isEmpty()) cards
            else cards.filter { it.name.lowercase().contains(q) || (it.department ?: "").lowercase().contains(q) },
        )
    }

    get("/faculty/{id}/reviews") {
        val uid = call.fUid()
        val fid = call.fIntParam("id")
        val detail = AppDb.query {
            val f = FacultyTable.selectAll().where { FacultyTable.id eq fid }.singleOrNull()
            if (f == null) {
                null
            } else {
                val all = FacultyReviewTable.selectAll()
                    .where { FacultyReviewTable.facultyId eq fid }
                    .orderBy(FacultyReviewTable.id to SortOrder.DESC)
                    .toList()
                val approved = all.filter { it[FacultyReviewTable.status] == "approved" }
                val mine = all.firstOrNull { it[FacultyReviewTable.userId] == uid }
                FacultyDetail(
                    faculty = cardOf(f, approved, mine?.get(FacultyReviewTable.status)),
                    reviews = approved.filter { it[FacultyReviewTable.userId] != uid }.map { reviewOf(it) },
                    mine = mine?.let { reviewOf(it) },
                )
            }
        } ?: throw fNotFound("Faculty not found")
        call.respond(detail)
    }

    put("/faculty/{id}/review") {
        val uid = call.fUid()
        if (call.fRole() != "student") throw fBad("Only students can write reviews")
        val fid = call.fIntParam("id")
        val req = call.receive<ReviewInput>()
        if (req.rating !in 1..5) throw fBad("Rating must be between 1 and 5")
        val text = req.comment.trim()
        if (text.length > 1000) throw fBad("Comment is too long (max 1000 characters)")
        AppDb.query {
            if (FacultyTable.selectAll().where { FacultyTable.id eq fid }.count() == 0L) {
                throw fNotFound("Faculty not found")
            }
            val existing = FacultyReviewTable.selectAll()
                .where { (FacultyReviewTable.facultyId eq fid) and (FacultyReviewTable.userId eq uid) }
                .firstOrNull()
            if (existing == null) {
                FacultyReviewTable.insert {
                    it[FacultyReviewTable.facultyId] = fid
                    it[FacultyReviewTable.userId] = uid
                    it[FacultyReviewTable.rating] = req.rating
                    it[FacultyReviewTable.comment] = text
                    it[FacultyReviewTable.status] = "pending"
                }
            } else {
                // Editing a review sends it back to moderation.
                FacultyReviewTable.update({ FacultyReviewTable.id eq existing[FacultyReviewTable.id] }) {
                    it[FacultyReviewTable.rating] = req.rating
                    it[FacultyReviewTable.comment] = text
                    it[FacultyReviewTable.status] = "pending"
                }
            }
        }
        call.respond(FeatureOk())
    }

    delete("/faculty/{id}/review") {
        val uid = call.fUid()
        val fid = call.fIntParam("id")
        AppDb.query {
            FacultyReviewTable.deleteWhere {
                (FacultyReviewTable.facultyId eq fid) and (FacultyReviewTable.userId eq uid)
            }
        }
        call.respond(FeatureOk())
    }

    // =====================================================================
    // Account: change own password (also used after an admin reset)
    // =====================================================================

    post("/me/password") {
        val uid = call.fUid()
        val req = call.receive<ChangePasswordInput>()
        if (req.newPassword.length < 8) throw fBad("New password must be at least 8 characters")
        val hash = AppDb.query {
            Users.selectAll().where { Users.id eq uid }.singleOrNull()?.get(Users.passwordHash)
        } ?: throw fNotFound("Account not found")
        // 400 (not 401) so a wrong current password does not log the user out.
        if (!BCrypt.checkpw(req.currentPassword, hash)) throw fBad("Current password is incorrect")
        val newHash = BCrypt.hashpw(req.newPassword, BCrypt.gensalt(10))
        AppDb.query { Users.update({ Users.id eq uid }) { it[Users.passwordHash] = newHash } }
        call.respond(FeatureOk())
    }

    // =====================================================================
    // Admin: moderate reviews
    // =====================================================================

    get("/admin/reviews") {
        call.fAdminOnly()
        val status = call.request.queryParameters["status"] ?: "pending"
        val items = AppDb.query {
            val rows = FacultyReviewTable.selectAll()
                .where { FacultyReviewTable.status eq status }
                .orderBy(FacultyReviewTable.id to SortOrder.ASC)
                .toList()
            val facultyNames = FacultyTable.selectAll().associate { it[FacultyTable.id] to it[FacultyTable.name] }
            val users = Users.selectAll().associate {
                it[Users.id] to Pair(it[Users.name] ?: "", it[Users.email])
            }
            rows.map { r ->
                val u = users[r[FacultyReviewTable.userId]]
                ModerationItem(
                    id = r[FacultyReviewTable.id],
                    facultyName = facultyNames[r[FacultyReviewTable.facultyId]] ?: "(removed)",
                    reviewerName = u?.first ?: "",
                    reviewerEmail = u?.second ?: "",
                    rating = r[FacultyReviewTable.rating],
                    comment = r[FacultyReviewTable.comment] ?: "",
                    status = r[FacultyReviewTable.status],
                )
            }
        }
        call.respond(items)
    }

    post("/admin/reviews/{id}/status") {
        call.fAdminOnly()
        val id = call.fIntParam("id")
        val req = call.receive<ReviewStatusInput>()
        if (req.status !in setOf("pending", "approved", "rejected")) throw fBad("Invalid status")
        val n = AppDb.query {
            FacultyReviewTable.update({ FacultyReviewTable.id eq id }) { it[FacultyReviewTable.status] = req.status }
        }
        if (n == 0) throw fNotFound("Review not found")
        call.respond(FeatureOk())
    }

    // =====================================================================
    // Admin: faculty
    // =====================================================================

    post("/admin/faculty") {
        call.fAdminOnly()
        val req = call.receive<FacultyInput>()
        val name = req.name.trim()
        if (name.isEmpty() || name.length > 255) throw fBad("Enter the faculty name")
        val dept = req.department?.trim()?.ifEmpty { null }
        AppDb.query {
            FacultyTable.insert {
                it[FacultyTable.name] = name
                it[FacultyTable.department] = dept
            }
        }
        call.respond(FeatureOk())
    }

    delete("/admin/faculty/{id}") {
        call.fAdminOnly()
        val id = call.fIntParam("id")
        AppDb.query {
            FacultyReviewTable.deleteWhere { FacultyReviewTable.facultyId eq id }
            FacultyTable.deleteWhere { FacultyTable.id eq id }
        }
        call.respond(FeatureOk())
    }

    // =====================================================================
    // Admin: users
    // =====================================================================

    get("/admin/users") {
        call.fAdminOnly()
        val users = AppDb.query {
            Users.selectAll().orderBy(Users.email to SortOrder.ASC).map {
                AdmUser(it[Users.id], it[Users.name] ?: "", it[Users.email], it[Users.role])
            }
        }
        call.respond(users)
    }

    post("/admin/users/{id}/role") {
        call.fAdminOnly()
        val me = call.fUid()
        val id = call.fIntParam("id")
        val req = call.receive<AdmRoleInput>()
        if (req.role !in setOf("student", "admin")) throw fBad("Role must be student or admin")
        if (id == me) throw fBad("You cannot change your own role")
        val n = AppDb.query { Users.update({ Users.id eq id }) { it[Users.role] = req.role } }
        if (n == 0) throw fNotFound("User not found")
        call.respond(FeatureOk())
    }

    post("/admin/users/{id}/reset-password") {
        call.fAdminOnly()
        val id = call.fIntParam("id")
        val temp = randomPassword()
        val hash = BCrypt.hashpw(temp, BCrypt.gensalt(10))
        val n = AppDb.query { Users.update({ Users.id eq id }) { it[Users.passwordHash] = hash } }
        if (n == 0) throw fNotFound("User not found")
        call.respond(TempPassword(temp))
    }

    delete("/admin/users/{id}") {
        call.fAdminOnly()
        val me = call.fUid()
        val id = call.fIntParam("id")
        if (id == me) throw fBad("You cannot remove your own account")
        try {
            AppDb.query {
                val u = Users.selectAll().where { Users.id eq id }.singleOrNull()
                    ?: throw fNotFound("User not found")
                if (u[Users.role] == "admin") throw fBad("Change this user to student before removing the account")
                FacultyReviewTable.deleteWhere { FacultyReviewTable.userId eq id }
                Enrollments.deleteWhere { Enrollments.userId eq id }
                AcademicEvents.deleteWhere { AcademicEvents.createdBy eq id }
                Users.deleteWhere { Users.id eq id }
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw fBad("This user still has linked data and cannot be removed")
        }
        call.respond(FeatureOk())
    }

    // =====================================================================
    // Admin: courses (new /admin/manage/... paths; the older POST routes stay untouched)
    // =====================================================================

    get("/admin/manage/courses") {
        call.fAdminOnly()
        val courses = AppDb.query {
            Courses.selectAll().orderBy(Courses.code to SortOrder.ASC).map {
                AdmCourse(
                    it[Courses.id],
                    it[Courses.code],
                    it[Courses.name],
                    it[Courses.credit]?.toDouble(),
                    it[Courses.department],
                )
            }
        }
        call.respond(courses)
    }

    post("/admin/manage/courses") {
        call.fAdminOnly()
        val req = call.receive<AdmCourseInput>()
        val code = req.code.trim().uppercase()
        val name = req.name.trim()
        if (code.isEmpty() || code.length > 50) throw fBad("Enter the course code")
        if (name.isEmpty() || name.length > 255) throw fBad("Enter the course name")
        val credit = req.credit ?: 3.0
        if (credit < 0.0 || credit > 20.0) throw fBad("Credit must be between 0 and 20")
        val dept = req.department?.trim()?.ifEmpty { null }
        AppDb.query {
            if (Courses.selectAll().where { Courses.code eq code }.count() > 0L) {
                throw ApiException(HttpStatusCode.Conflict, "A course with this code already exists")
            }
            Courses.insert {
                it[Courses.code] = code
                it[Courses.name] = name
                it[Courses.credit] = BigDecimal.valueOf(credit)
                it[Courses.department] = dept
            }
        }
        call.respond(FeatureOk())
    }

    put("/admin/manage/courses/{id}") {
        call.fAdminOnly()
        val id = call.fIntParam("id")
        val req = call.receive<AdmCourseInput>()
        val code = req.code.trim().uppercase()
        val name = req.name.trim()
        if (code.isEmpty() || code.length > 50) throw fBad("Enter the course code")
        if (name.isEmpty() || name.length > 255) throw fBad("Enter the course name")
        val credit = req.credit ?: 3.0
        if (credit < 0.0 || credit > 20.0) throw fBad("Credit must be between 0 and 20")
        val dept = req.department?.trim()?.ifEmpty { null }
        val n = AppDb.query {
            val clash = Courses.selectAll()
                .where { (Courses.code eq code) and (Courses.id neq id) }
                .count()
            if (clash > 0L) throw ApiException(HttpStatusCode.Conflict, "A course with this code already exists")
            Courses.update({ Courses.id eq id }) {
                it[Courses.code] = code
                it[Courses.name] = name
                it[Courses.credit] = BigDecimal.valueOf(credit)
                it[Courses.department] = dept
            }
        }
        if (n == 0) throw fNotFound("Course not found")
        call.respond(FeatureOk())
    }

    delete("/admin/manage/courses/{id}") {
        call.fAdminOnly()
        val id = call.fIntParam("id")
        try {
            AppDb.query {
                Enrollments.deleteWhere { Enrollments.courseId eq id }
                Resources.deleteWhere { Resources.courseId eq id }
                AcademicEvents.deleteWhere { AcademicEvents.courseId eq id }
                Courses.deleteWhere { Courses.id eq id }
            }
        } catch (e: Exception) {
            throw fBad("This course still has linked data and cannot be removed")
        }
        call.respond(FeatureOk())
    }

    // =====================================================================
    // Admin: resources
    // =====================================================================

    get("/admin/manage/resources") {
        call.fAdminOnly()
        val items = AppDb.query {
            val codes = Courses.selectAll().associate { it[Courses.id] to it[Courses.code] }
            Resources.selectAll().orderBy(Resources.id to SortOrder.DESC).map {
                AdmResource(
                    id = it[Resources.id],
                    courseId = it[Resources.courseId],
                    courseCode = codes[it[Resources.courseId]] ?: "?",
                    title = it[Resources.title],
                    type = it[Resources.resourceType] ?: "other",
                    url = it[Resources.fileUrl],
                )
            }
        }
        call.respond(items)
    }

    post("/admin/manage/resources") {
        call.fAdminOnly()
        val me = call.fUid()
        val req = call.receive<AdmResourceInput>()
        val title = req.title.trim()
        if (title.isEmpty() || title.length > 255) throw fBad("Enter a title")
        if (req.type !in resourceTypes) throw fBad("Invalid resource type")
        val url = checkHttps(req.url)
        AppDb.query {
            if (Courses.selectAll().where { Courses.id eq req.courseId }.count() == 0L) {
                throw fBad("Unknown course")
            }
            Resources.insert {
                it[Resources.courseId] = req.courseId
                it[Resources.uploadedBy] = me
                it[Resources.title] = title
                it[Resources.resourceType] = req.type
                it[Resources.fileUrl] = url
            }
        }
        call.respond(FeatureOk())
    }

    put("/admin/manage/resources/{id}") {
        call.fAdminOnly()
        val id = call.fIntParam("id")
        val req = call.receive<AdmResourceInput>()
        val title = req.title.trim()
        if (title.isEmpty() || title.length > 255) throw fBad("Enter a title")
        if (req.type !in resourceTypes) throw fBad("Invalid resource type")
        val url = checkHttps(req.url)
        val n = AppDb.query {
            if (Courses.selectAll().where { Courses.id eq req.courseId }.count() == 0L) {
                throw fBad("Unknown course")
            }
            Resources.update({ Resources.id eq id }) {
                it[Resources.courseId] = req.courseId
                it[Resources.title] = title
                it[Resources.resourceType] = req.type
                it[Resources.fileUrl] = url
            }
        }
        if (n == 0) throw fNotFound("Resource not found")
        call.respond(FeatureOk())
    }

    delete("/admin/manage/resources/{id}") {
        call.fAdminOnly()
        val id = call.fIntParam("id")
        AppDb.query { Resources.deleteWhere { Resources.id eq id } }
        call.respond(FeatureOk())
    }
}
