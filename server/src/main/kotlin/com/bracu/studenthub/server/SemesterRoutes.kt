package com.bracu.studenthub.server

import io.ktor.http.HttpStatusCode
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
import org.jetbrains.exposed.sql.SqlExpressionBuilder.neq
import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update

object SemesterTable : Table("semesters") {
    val id = integer("semester_id").autoIncrement()
    val name = varchar("name", 50)
    val isActive = bool("is_active")
    override val primaryKey = PrimaryKey(id)
}

/** The semester students enroll in right now. Admins can switch it; old semesters stay as history. */
object Semesters {
    @Volatile
    private var cached: String? = null

    fun active(): String {
        cached?.let { return it }
        val name = transaction {
            SemesterTable.selectAll().where { SemesterTable.isActive eq true }.firstOrNull()?.get(SemesterTable.name)
        } ?: Config.semester
        cached = name
        return name
    }

    fun invalidate() {
        cached = null
    }
}

@Serializable
data class SemesterDto(val id: Int, val name: String, val active: Boolean)

@Serializable
data class SemesterInput(val name: String, val activate: Boolean = false)

@Serializable
data class HistoryCourse(val id: Int, val code: String, val name: String, val credit: Double? = null)

@Serializable
data class SemesterHistory(val name: String, val active: Boolean, val courses: List<HistoryCourse>)

private fun semBad(message: String) = ApiException(HttpStatusCode.BadRequest, message)

fun Route.semesterRoutes() {

    get("/semesters") {
        val list = AppDb.query {
            SemesterTable.selectAll().orderBy(SemesterTable.id to SortOrder.DESC)
                .map { SemesterDto(it[SemesterTable.id], it[SemesterTable.name], it[SemesterTable.isActive]) }
        }
        call.respond(list)
    }

    // Course history of the signed-in student, newest semester first (the active one is always listed).
    get("/me/semesters") {
        val uid = call.userId()
        val history = AppDb.query {
            val semesters = SemesterTable.selectAll().orderBy(SemesterTable.id to SortOrder.DESC).toList()
            val courses = Courses.selectAll().associateBy { it[Courses.id] }
            val mine = Enrollments.selectAll().where { Enrollments.userId eq uid }.toList().groupBy { it[Enrollments.semester] }
            semesters.mapNotNull { s ->
                val name = s[SemesterTable.name]
                val active = s[SemesterTable.isActive]
                val taken = mine[name].orEmpty().mapNotNull { e -> courses[e[Enrollments.courseId]] }
                if (taken.isEmpty() && !active) {
                    null
                } else {
                    SemesterHistory(
                        name = name,
                        active = active,
                        courses = taken.sortedBy { it[Courses.code] }.map {
                            HistoryCourse(it[Courses.id], it[Courses.code], it[Courses.name], it[Courses.credit]?.toDouble())
                        },
                    )
                }
            }
        }
        call.respond(history)
    }

    post("/admin/semesters") {
        call.requireAdmin()
        val req = call.receive<SemesterInput>()
        val name = req.name.trim().replace(Regex("\\s+"), " ")
        if (name.length < 3 || name.length > 50) throw semBad("Enter a semester name like Spring 2027")
        AppDb.query {
            if (SemesterTable.selectAll().where { SemesterTable.name eq name }.count() > 0L) {
                throw ApiException(HttpStatusCode.Conflict, "This semester already exists")
            }
            if (req.activate) SemesterTable.update({ SemesterTable.isActive eq true }) { it[SemesterTable.isActive] = false }
            SemesterTable.insert {
                it[SemesterTable.name] = name
                it[SemesterTable.isActive] = req.activate
            }
        }
        Semesters.invalidate()
        call.respond(FeatureOk())
    }

    post("/admin/semesters/{id}/activate") {
        call.requireAdmin()
        val id = call.parameters["id"]?.toIntOrNull() ?: throw semBad("Invalid id")
        AppDb.query {
            if (SemesterTable.selectAll().where { SemesterTable.id eq id }.count() == 0L) {
                throw ApiException(HttpStatusCode.NotFound, "Semester not found")
            }
            SemesterTable.update({ SemesterTable.id neq id }) { it[SemesterTable.isActive] = false }
            SemesterTable.update({ SemesterTable.id eq id }) { it[SemesterTable.isActive] = true }
        }
        Semesters.invalidate()
        call.respond(FeatureOk())
    }

    delete("/admin/semesters/{id}") {
        call.requireAdmin()
        val id = call.parameters["id"]?.toIntOrNull() ?: throw semBad("Invalid id")
        AppDb.query {
            val s = SemesterTable.selectAll().where { SemesterTable.id eq id }.singleOrNull()
                ?: throw ApiException(HttpStatusCode.NotFound, "Semester not found")
            if (s[SemesterTable.isActive]) throw semBad("Switch to another semester before deleting this one")
            val name = s[SemesterTable.name]
            val used = Enrollments.selectAll().where { Enrollments.semester eq name }.count() +
                ExamSlots.selectAll().where { ExamSlots.semester eq name }.count()
            if (used > 0L) throw semBad("This semester has enrollments or exam data, so it is kept as history")
            SemesterTable.deleteWhere { SemesterTable.id eq id }
        }
        call.respond(FeatureOk())
    }
}
