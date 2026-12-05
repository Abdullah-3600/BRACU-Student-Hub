package com.bracu.studenthub.server

import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.transactions.transaction
import org.mindrot.jbcrypt.BCrypt
import org.slf4j.LoggerFactory
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Creates the admin account and demo data the first time the server runs against an empty database. */
object Seed {
    private val log = LoggerFactory.getLogger("Seed")

    fun run() = transaction {
        val adminId = seedAdmin()
        seedCourses()
        seedResources(adminId)
        seedEvents(adminId)
    }

    private fun seedAdmin(): Int {
        val existing = Users.selectAll().where { Users.email eq Config.adminEmail }.firstOrNull()
        if (existing != null) return existing[Users.id]

        val password = Config.adminPassword ?: Config.DEFAULT_ADMIN_PASSWORD
        val hash = BCrypt.hashpw(password, BCrypt.gensalt(10))
        val adminEmailValue = Config.adminEmail
        val id = Users.insert {
            it[Users.name] = "Admin"
            it[Users.email] = adminEmailValue
            it[Users.passwordHash] = hash
            it[Users.role] = "admin"
            it[Users.createdAt] = OffsetDateTime.now()
        }[Users.id]
        if (Config.adminPassword == null) {
            log.warn("Seeded admin account ${Config.adminEmail} with the DEFAULT password. Set ADMIN_PASSWORD in production.")
        } else {
            log.info("Seeded admin account ${Config.adminEmail}")
        }
        return id
    }

    private data class SeedCourse(val code: String, val name: String, val credit: String, val dept: String)

    private fun seedCourses() {
        if (Courses.selectAll().any()) return
        listOf(
            SeedCourse("CSE 489", "Mobile Application Development", "3.0", "CSE"),
            SeedCourse("CSE 220", "Data Structures", "3.0", "CSE"),
            SeedCourse("CSE 221", "Algorithms", "3.0", "CSE"),
            SeedCourse("CSE 230", "Discrete Mathematics", "3.0", "CSE"),
            SeedCourse("CSE 250", "Circuits and Electronics", "3.0", "CSE"),
            SeedCourse("MAT 120", "Calculus I", "3.0", "MNS"),
            SeedCourse("MAT 215", "Linear Algebra", "3.0", "MNS"),
            SeedCourse("PHY 111", "Principles of Physics I", "3.0", "MNS"),
        ).forEach { c ->
            Courses.insert {
                it[Courses.code] = c.code
                it[Courses.name] = c.name
                it[Courses.credit] = BigDecimal(c.credit)
                it[Courses.department] = c.dept
            }
        }
    }

    private fun courseId(code: String): Int? =
        Courses.selectAll().where { Courses.code eq code }.firstOrNull()?.get(Courses.id)

    private data class SeedResource(val code: String, val title: String, val url: String, val type: String)

    private fun seedResources(adminId: Int) {
        if (Resources.selectAll().any()) return
        // Placeholder links: replace them from the admin endpoints with your real material.
        listOf(
            SeedResource("CSE 489", "Android Basics course (slides and guides)", "https://developer.android.com/courses", "lecture_slide"),
            SeedResource("CSE 489", "Android Developers on YouTube", "https://www.youtube.com/@AndroidDevelopers", "lecture_slide"),
            SeedResource("CSE 489", "Lab 1 - Your first Android app", "https://developer.android.com/codelabs", "lab_material"),
            SeedResource("CSE 489", "Past questions (Drive folder)", "https://drive.google.com", "past_question"),
            SeedResource("MAT 120", "Calculus I lecture notes", "https://www.khanacademy.org/math/calculus-1", "lecture_slide"),
            SeedResource("MAT 120", "Past questions (Drive folder)", "https://drive.google.com", "past_question"),
            SeedResource("CSE 220", "Linked list visualisation", "https://visualgo.net/en/list", "lecture_slide"),
            SeedResource("CSE 220", "Lab - Stacks and queues (GitHub)", "https://github.com", "lab_material"),
        ).forEach { r ->
            val cid = courseId(r.code) ?: return@forEach
            Resources.insert {
                it[Resources.courseId] = cid
                it[Resources.uploadedBy] = adminId
                it[Resources.title] = r.title
                it[Resources.fileUrl] = r.url
                it[Resources.resourceType] = r.type
                it[Resources.createdAt] = OffsetDateTime.now()
            }
        }
    }

    private data class SeedEvent(val code: String?, val title: String, val days: Long, val hour: Int, val minute: Int, val type: String)

    private fun seedEvents(adminId: Int) {
        if (AcademicEvents.selectAll().any()) return
        val dhaka = ZoneOffset.ofHours(6)
        listOf(
            SeedEvent("CSE 489", "CSE 489 Assignment 2", 2, 23, 59, "assignment"),
            SeedEvent("MAT 120", "MAT 120 Quiz 1", 4, 10, 0, "quiz"),
            SeedEvent("CSE 220", "CSE 220 Lab Test", 6, 9, 0, "exam"),
            SeedEvent("CSE 489", "CSE 489 Midterm", 9, 10, 0, "exam"),
            SeedEvent(null, "Advising period opens", 12, 9, 0, "other"),
        ).forEach { e ->
            val cid = e.code?.let { courseId(it) }
            val whenAt = OffsetDateTime.now(dhaka).plusDays(e.days)
                .withHour(e.hour).withMinute(e.minute).withSecond(0).withNano(0)
            AcademicEvents.insert {
                it[AcademicEvents.courseId] = cid
                it[AcademicEvents.createdBy] = adminId
                it[AcademicEvents.title] = e.title
                it[AcademicEvents.eventDate] = whenAt
                it[AcademicEvents.eventType] = e.type
            }
        }
    }
}
