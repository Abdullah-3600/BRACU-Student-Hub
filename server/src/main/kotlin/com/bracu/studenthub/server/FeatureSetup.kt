package com.bracu.studenthub.server

import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import org.mindrot.jbcrypt.BCrypt

/**
 * Call once at startup, right after Seed.run().
 *  1. makes sure the faculty tables have the columns v1.1 needs
 *  2. seeds placeholder faculty on an empty table
 *  3. optional admin password reset (ADMIN_PASSWORD_RESET=true)
 *  4. prints a SCHEMA CHECK line for every table the new routes touch
 */
fun runFeatureSetup() {
    val statements = listOf(
        "CREATE TABLE IF NOT EXISTS faculty (faculty_id SERIAL PRIMARY KEY, name VARCHAR(255) NOT NULL, department VARCHAR(255))",
        "CREATE TABLE IF NOT EXISTS faculty_reviews (review_id SERIAL PRIMARY KEY, faculty_id INT NOT NULL, user_id INT NOT NULL, rating INT NOT NULL, comment TEXT, status VARCHAR(50) NOT NULL DEFAULT 'pending', created_at TIMESTAMPTZ DEFAULT now())",
        "ALTER TABLE faculty ADD COLUMN IF NOT EXISTS department VARCHAR(255)",
        "ALTER TABLE faculty_reviews ADD COLUMN IF NOT EXISTS comment TEXT",
        "ALTER TABLE faculty_reviews ADD COLUMN IF NOT EXISTS status VARCHAR(50) NOT NULL DEFAULT 'pending'",
    )
    statements.forEach { sql ->
        try {
            transaction { exec(sql) }
        } catch (e: Exception) {
            println("FEATURE SETUP: skipped a statement (${e.message?.lineSequence()?.firstOrNull()})")
        }
    }

    try {
        transaction {
            if (FacultyTable.selectAll().count() == 0L) {
                listOf(
                    "Demo Faculty 1" to "CSE",
                    "Demo Faculty 2" to "CSE",
                    "Demo Faculty 3" to "MNS",
                    "Demo Faculty 4" to "ENH",
                ).forEach { (n, d) ->
                    FacultyTable.insert {
                        it[FacultyTable.name] = n
                        it[FacultyTable.department] = d
                    }
                }
                println("FEATURE SETUP: seeded placeholder faculty (replace them from Admin > Manage Faculty)")
            }
        }
    } catch (e: Exception) {
        println("FEATURE SETUP: faculty seed failed: ${e.message?.lineSequence()?.firstOrNull()}")
    }

    resetAdminPasswordIfRequested()
    logSchemaCheck()
}

private fun resetAdminPasswordIfRequested() {
    if (System.getenv("ADMIN_PASSWORD_RESET")?.trim()?.lowercase() != "true") return
    val email = System.getenv("ADMIN_EMAIL")?.trim()?.lowercase()
    val password = System.getenv("ADMIN_PASSWORD")
    if (email.isNullOrBlank() || password == null) {
        println("ADMIN RESET: ADMIN_EMAIL and ADMIN_PASSWORD must both be set")
        return
    }
    if (password.length < 10) {
        println("ADMIN RESET: ADMIN_PASSWORD must be at least 10 characters, nothing changed")
        return
    }
    try {
        val hash = BCrypt.hashpw(password, BCrypt.gensalt(10))
        val n = transaction {
            Users.update({ (Users.email eq email) and (Users.role eq "admin") }) {
                it[Users.passwordHash] = hash
            }
        }
        println("ADMIN RESET: updated $n admin account(s). Remove ADMIN_PASSWORD_RESET from the environment now.")
    } catch (e: Exception) {
        println("ADMIN RESET failed: ${e.message?.lineSequence()?.firstOrNull()}")
    }
}

private fun logSchemaCheck() {
    val expected = mapOf(
        "faculty" to listOf("faculty_id", "name", "department"),
        "faculty_reviews" to listOf("review_id", "faculty_id", "user_id", "rating", "comment", "status"),
        "courses" to listOf("course_id", "course_code", "course_name", "credit", "department"),
        "resources" to listOf("resource_id", "course_id", "uploaded_by", "title", "resource_type", "file_url"),
    )
    try {
        val actual = mutableMapOf<String, MutableSet<String>>()
        transaction {
            val names = expected.keys.joinToString(",") { "'$it'" }
            exec(
                "SELECT table_name, column_name FROM information_schema.columns " +
                    "WHERE table_schema = current_schema() AND table_name IN ($names)",
            ) { rs ->
                while (rs.next()) {
                    actual.getOrPut(rs.getString(1)) { mutableSetOf() }.add(rs.getString(2))
                }
                Unit
            }
        }
        var allGood = true
        expected.forEach { (table, columns) ->
            val have = actual[table].orEmpty()
            val missing = columns.filter { it !in have }
            if (missing.isNotEmpty()) {
                allGood = false
                println("SCHEMA CHECK: table '$table' is missing expected columns $missing. It actually has: ${have.sorted()}")
            }
        }
        if (allGood) println("SCHEMA CHECK: all v1.1 columns found")
    } catch (e: Exception) {
        println("SCHEMA CHECK failed to run: ${e.message?.lineSequence()?.firstOrNull()}")
    }
}
