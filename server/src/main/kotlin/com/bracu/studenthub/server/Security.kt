package com.bracu.studenthub.server

import com.auth0.jwt.JWT
import com.auth0.jwt.JWTVerifier
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import java.util.Date

object Security {
    private const val ISSUER = "bracu-student-hub"
    private const val SEVEN_DAYS_MS = 7L * 24 * 60 * 60 * 1000
    private val algorithm: Algorithm = Algorithm.HMAC256(Config.jwtSecret)

    val verifier: JWTVerifier = JWT.require(algorithm).withIssuer(ISSUER).build()

    fun createToken(userId: Int, role: String): String = JWT.create()
        .withIssuer(ISSUER)
        .withClaim("userId", userId)
        .withClaim("role", role)
        .withExpiresAt(Date(System.currentTimeMillis() + SEVEN_DAYS_MS))
        .sign(algorithm)
}

class ApiException(val status: HttpStatusCode, message: String) : RuntimeException(message)

fun ApplicationCall.userId(): Int =
    principal<JWTPrincipal>()?.payload?.getClaim("userId")?.asInt()
        ?: throw ApiException(HttpStatusCode.Unauthorized, "Unauthorized")

fun ApplicationCall.isAdmin(): Boolean =
    principal<JWTPrincipal>()?.payload?.getClaim("role")?.asString() == "admin"

fun ApplicationCall.requireAdmin() {
    if (!isAdmin()) throw ApiException(HttpStatusCode.Forbidden, "Admin access required")
}
