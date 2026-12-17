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
import io.ktor.server.routing.route
import org.jetbrains.exposed.exceptions.ExposedSQLException
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.greaterEq
import org.mindrot.jbcrypt.BCrypt
import java.math.BigDecimal
import java.net.URI
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
private val ISO: DateTimeFormatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME
private val RESOURCE_TYPES = setOf("lecture_slide", "lab_material", "past_question", "other")

private fun bad(message: String) = ApiException(HttpStatusCode.BadRequest, message)

private suspend inline fun <reified T : Any> ApplicationCall.body(): T =
    try {
        receive<T>()
    } catch (e: Exception) {
        throw bad("Invalid request body")
    }

private fun ApplicationCall.intParam(name: String): Int =
    parameters[name]?.toIntOrNull() ?: throw bad("Invalid $name")

private fun parseDate(text: String): OffsetDateTime =
    try {
        OffsetDateTime.parse(text.trim())
    } catch (e: DateTimeParseException) {
        throw bad("Invalid date. Use ISO-8601, e.g. 2026-12-10T14:30:00+06:00")
    }

private fun validateHttpsUrl(text: String): String {
    val value = text.trim()
    val uri = try {
        URI(value)
    } catch (e: Exception) {
        throw bad("Link must be a valid https:// URL")
    }
    if (uri.scheme?.lowercase() != "https" || uri.host.isNullOrBlank()) {
        throw bad("Link must be a valid https:// URL")
    }
    return value
}

// ---------------------------------------------------------------- auth

fun Route.authRoutes() {
    post("/auth/register") {
        val req = call.body<RegisterRequest>()
        val nameText = req.name.trim()
        val emailText = req.email.trim().lowercase()

        if (nameText.length < 2) throw bad("Please enter your full name")
        if (!EMAIL_REGEX.matches(emailText)) throw bad("Please enter a valid email address")
        if (!emailText.endsWith("@" + Config.allowedEmailDomain)) {
            throw bad("Please register with your @${Config.allowedEmailDomain} email address")
        }
        if (req.password.length < 8) throw bad("Password must be at least 8 characters")

        val hash = BCrypt.hashpw(req.password, BCrypt.gensalt(10))
        val conflict = ApiException(HttpStatusCode.Conflict, "An account with this email already exists")

        val user: UserDto = try {
            AppDb.query {
                if (Users.selectAll().where { Users.email eq emailText }.any()) throw conflict
                val newId = Users.insert {
                    it[Users.name] = nameText
                    it[Users.email] = emailText
                    it[Users.passwordHash] = hash
                    it[Users.role] = "student" // always student; admins are created by the seed script only
                    it[Users.createdAt] = OffsetDateTime.now()
                }[Users.id]
                UserDto(newId, nameText, emailText, "student")
            }
        } catch (e: ExposedSQLException) {
            throw conflict
        }
        call.respond(HttpStatusCode.Created, AuthResponse(Security.createToken(user.id, user.role), user))
    }

    post("/auth/login") {
        val req = call.body<LoginRequest>()
        val emailText = req.email.trim().lowercase()
        val row = AppDb.query { Users.selectAll().where { Users.email eq emailText }.firstOrNull()?.let { it.toUser() to it[Users.passwordHash] } }
        if (row == null || !BCrypt.checkpw(req.password, row.second)) {
            throw ApiException(HttpStatusCode.Unauthorized, "Invalid email or password")
        }
        val user = row.first
        call.respond(AuthResponse(Security.createToken(user.id, user.role), user))
    }
}

// ---------------------------------------------------------------- profile

fun Route.profileRoutes() {
    get("/me") {
        val uid = call.userId()
        val user = AppDb.query { Users.selectAll().where { Users.id eq uid }.firstOrNull()?.toUser() }
            ?: throw ApiException(HttpStatusCode.Unauthorized, "Unauthorized")
        call.respond(user)
    }
}

// ---------------------------------------------------------------- courses and enrollment

fun Route.courseRoutes() {
    get("/courses") {
        val list = AppDb.query { Courses.selectAll().orderBy(Courses.code).map { it.toCourse() } }
        call.respond(list)
    }

    get("/me/courses") {
        val uid = call.userId()
        val list = AppDb.query {
            Enrollments.join(Courses, JoinType.INNER, Enrollments.courseId, Courses.id)
                .selectAll()
                .where { (Enrollments.userId eq uid) and (Enrollments.semester eq Semesters.active()) }
                .orderBy(Courses.code)
                .map { it.toCourse() }
        }
        call.respond(list)
    }

    post("/me/courses/{courseId}") {
        val uid = call.userId()
        val cid = call.intParam("courseId")
        AppDb.query {
            if (!Courses.selectAll().where { Courses.id eq cid }.any()) {
                throw ApiException(HttpStatusCode.NotFound, "Course not found")
            }
            val already = Enrollments.selectAll().where {
                (Enrollments.userId eq uid) and (Enrollments.courseId eq cid) and (Enrollments.semester eq Semesters.active())
            }.any()
            if (!already) {
                Enrollments.insert {
                    it[Enrollments.userId] = uid
                    it[Enrollments.courseId] = cid
                    it[Enrollments.semester] = Semesters.active()
                }
            }
            Unit
        }
        call.respond(OkResponse())
    }

    delete("/me/courses/{courseId}") {
        val uid = call.userId()
        val cid = call.intParam("courseId")
        AppDb.query {
            Enrollments.deleteWhere {
                (Enrollments.userId eq uid) and (Enrollments.courseId eq cid) and (Enrollments.semester eq Semesters.active())
            }
            Unit
        }
        call.respond(OkResponse())
    }
}

// ---------------------------------------------------------------- resources

fun Route.resourceRoutes() {
    get("/resources") {
        val cid = call.request.queryParameters["courseId"]?.toIntOrNull() ?: throw bad("courseId is required")
        val me = call.userId()
        val list = AppDb.query {
            val base = Resources.join(Users, JoinType.INNER, Resources.uploadedBy, Users.id)
                .selectAll()
                .where { Resources.courseId eq cid }
                .map {
                    ResourceDto(
                        id = it[Resources.id],
                        courseId = it[Resources.courseId],
                        title = it[Resources.title],
                        url = it[Resources.fileUrl],
                        type = it[Resources.resourceType] ?: "other",
                        uploadedBy = it[Users.name],
                        createdAt = it[Resources.createdAt]?.let { t -> ISO.format(t) },
                    )
                }
            val ratings = ResourceRatings.selectAll().toList().groupBy { it[ResourceRatings.resourceId] }
            base.map { r ->
                val rs = ratings[r.id].orEmpty()
                r.copy(
                    avgRating = if (rs.isEmpty()) null else Math.round(rs.map { x -> x[ResourceRatings.rating] }.average() * 10) / 10.0,
                    ratingCount = rs.size,
                    myRating = rs.firstOrNull { x -> x[ResourceRatings.userId] == me }?.get(ResourceRatings.rating),
                )
            }
        }
        call.respond(list.sortedWith(compareBy({ it.type }, { it.title.lowercase() })))
    }
}

// ---------------------------------------------------------------- events and reminders

fun Route.eventRoutes() {
    get("/events") {
        val uid = call.userId()
        val now = OffsetDateTime.now()
        val list = AppDb.query {
            val enrolled: Set<Int> = Enrollments.selectAll()
                .where { (Enrollments.userId eq uid) and (Enrollments.semester eq Semesters.active()) }
                .map { it[Enrollments.courseId] }
                .toSet()

            // Visible: my own reminders (personal) + official events (created by an admin) for my
            // enrolled courses or with no course.
            AcademicEvents.join(Users, JoinType.INNER, AcademicEvents.createdBy, Users.id)
                .join(Courses, JoinType.LEFT, AcademicEvents.courseId, Courses.id)
                .selectAll()
                .where {
                    (AcademicEvents.eventDate greaterEq now) and
                        ((AcademicEvents.createdBy eq uid) or (Users.role eq "admin"))
                }
                .orderBy(AcademicEvents.eventDate to SortOrder.ASC)
                .map {
                    EventDto(
                        id = it[AcademicEvents.id],
                        courseId = it[AcademicEvents.courseId],
                        courseCode = it.getOrNull(Courses.code),
                        title = it[AcademicEvents.title],
                        eventDate = ISO.format(it[AcademicEvents.eventDate]),
                        eventType = it[AcademicEvents.eventType],
                        personal = it[Users.role] != "admin",
                    )
                }
                .filter { e -> e.personal || e.courseId == null || e.courseId in enrolled }
        }
        call.respond(list)
    }

    post("/events") {
        val uid = call.userId()
        if (call.isAdmin()) {
            throw ApiException(HttpStatusCode.Forbidden, "Admins publish events through /api/admin/events")
        }
        val req = call.body<CreateReminderRequest>()
        val titleText = req.title.trim()
        if (titleText.isEmpty() || titleText.length > 120) throw bad("Title must be 1 to 120 characters")
        val whenAt = parseDate(req.eventDate)
        if (whenAt.isBefore(OffsetDateTime.now())) throw bad("Please pick a time in the future")
        val requestedCourse = req.courseId

        val dto = AppDb.query {
            val code: String? = requestedCourse?.let { cid ->
                Courses.selectAll().where { Courses.id eq cid }.firstOrNull()?.get(Courses.code)
                    ?: throw bad("Unknown course")
            }
            val newId = AcademicEvents.insert {
                it[AcademicEvents.courseId] = requestedCourse
                it[AcademicEvents.createdBy] = uid
                it[AcademicEvents.title] = titleText
                it[AcademicEvents.eventDate] = whenAt
                it[AcademicEvents.eventType] = "reminder"
            }[AcademicEvents.id]
            EventDto(newId, requestedCourse, code, titleText, ISO.format(whenAt), "reminder", true)
        }
        call.respond(HttpStatusCode.Created, dto)
    }

    delete("/events/{id}") {
        val uid = call.userId()
        val eventId = call.intParam("id")
        val deleted = AppDb.query {
            val row = AcademicEvents.selectAll().where { AcademicEvents.id eq eventId }.firstOrNull()
            if (row == null || row[AcademicEvents.createdBy] != uid || row[AcademicEvents.eventType] != "reminder") {
                0
            } else {
                AcademicEvents.deleteWhere { AcademicEvents.id eq eventId }
            }
        }
        if (deleted == 0) throw ApiException(HttpStatusCode.NotFound, "Reminder not found")
        call.respond(OkResponse())
    }
}

// ---------------------------------------------------------------- admin (API only for now)

fun Route.adminRoutes() {
    route("/admin") {
        post("/courses") {
            call.requireAdmin()
            val req = call.body<CreateCourseRequest>()
            val codeText = req.code.trim().uppercase()
            val nameText = req.name.trim()
            if (codeText.isEmpty() || nameText.isEmpty()) throw bad("code and name are required")
            val conflict = ApiException(HttpStatusCode.Conflict, "A course with this code already exists")
            val dto = try {
                AppDb.query {
                    if (Courses.selectAll().where { Courses.code eq codeText }.any()) throw conflict
                    val newId = Courses.insert {
                        it[Courses.code] = codeText
                        it[Courses.name] = nameText
                        it[Courses.credit] = req.credit?.let { c -> BigDecimal.valueOf(c) }
                        it[Courses.department] = req.department?.trim()
                    }[Courses.id]
                    CourseDto(newId, codeText, nameText, req.credit, req.department?.trim())
                }
            } catch (e: ExposedSQLException) {
                throw conflict
            }
            call.respond(HttpStatusCode.Created, dto)
        }

        post("/resources") {
            call.requireAdmin()
            val uid = call.userId()
            val req = call.body<CreateResourceRequest>()
            val titleText = req.title.trim()
            if (titleText.isEmpty()) throw bad("title is required")
            val url = validateHttpsUrl(req.fileUrl)
            val type = req.resourceType.trim().lowercase()
            if (type !in RESOURCE_TYPES) throw bad("resourceType must be one of: ${RESOURCE_TYPES.joinToString()}")

            val dto = AppDb.query {
                if (!Courses.selectAll().where { Courses.id eq req.courseId }.any()) throw bad("Unknown course")
                val now = OffsetDateTime.now()
                val newId = Resources.insert {
                    it[Resources.courseId] = req.courseId
                    it[Resources.uploadedBy] = uid
                    it[Resources.title] = titleText
                    it[Resources.fileUrl] = url
                    it[Resources.resourceType] = type
                    it[Resources.createdAt] = now
                }[Resources.id]
                ResourceDto(newId, req.courseId, titleText, url, type, "Admin", ISO.format(now))
            }
            call.respond(HttpStatusCode.Created, dto)
        }

        post("/events") {
            call.requireAdmin()
            val uid = call.userId()
            val req = call.body<CreateEventRequest>()
            val titleText = req.title.trim()
            val typeText = req.eventType.trim().lowercase()
            if (titleText.isEmpty() || typeText.isEmpty()) throw bad("title and eventType are required")
            val whenAt = parseDate(req.eventDate)
            val requestedCourse = req.courseId

            val dto = AppDb.query {
                val code: String? = requestedCourse?.let { cid ->
                    Courses.selectAll().where { Courses.id eq cid }.firstOrNull()?.get(Courses.code)
                        ?: throw bad("Unknown course")
                }
                val newId = AcademicEvents.insert {
                    it[AcademicEvents.courseId] = requestedCourse
                    it[AcademicEvents.createdBy] = uid
                    it[AcademicEvents.title] = titleText
                    it[AcademicEvents.eventDate] = whenAt
                    it[AcademicEvents.eventType] = typeText
                }[AcademicEvents.id]
                EventDto(newId, requestedCourse, code, titleText, ISO.format(whenAt), typeText, false)
            }
            call.respond(HttpStatusCode.Created, dto)
        }
    }
}
