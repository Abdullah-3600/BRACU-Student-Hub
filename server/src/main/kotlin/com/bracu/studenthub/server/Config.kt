package com.bracu.studenthub.server

object Config {
    /** Registration is only allowed for emails ending with @<this domain>. */
    val allowedEmailDomain: String = (System.getenv("ALLOWED_EMAIL_DOMAIN") ?: "g.bracu.ac.bd").trim().lowercase()

    /** The single active semester (stored in enrollments.semester). */
    val semester: String = System.getenv("ACTIVE_SEMESTER") ?: "Fall 2026"

    val adminEmail: String = (System.getenv("ADMIN_EMAIL") ?: "admin@g.bracu.ac.bd").trim().lowercase()
    val adminPassword: String? = System.getenv("ADMIN_PASSWORD")
    const val DEFAULT_ADMIN_PASSWORD = "Admin@12345"

    val jwtSecret: String = System.getenv("JWT_SECRET") ?: "dev-only-secret-change-me-in-production"
}
