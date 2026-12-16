package com.bracu.studenthub.server

import kotlinx.serialization.Serializable

@Serializable data class RegisterRequest(val name: String, val email: String, val password: String)
@Serializable data class LoginRequest(val email: String, val password: String)
@Serializable data class UserDto(val id: Int, val name: String, val email: String, val role: String)
@Serializable data class AuthResponse(val token: String, val user: UserDto)

@Serializable
data class CourseDto(
    val id: Int,
    val code: String,
    val name: String,
    val credit: Double? = null,
    val department: String? = null,
)

@Serializable
data class ResourceDto(
    val id: Int,
    val courseId: Int,
    val title: String,
    val url: String,
    val type: String,
    val uploadedBy: String? = null,
    val createdAt: String? = null,
    val avgRating: Double? = null,
    val ratingCount: Int = 0,
    val myRating: Int? = null,
)

@Serializable
data class EventDto(
    val id: Int,
    val courseId: Int? = null,
    val courseCode: String? = null,
    val title: String,
    val eventDate: String,
    val eventType: String,
    val personal: Boolean = false,
)

@Serializable data class CreateReminderRequest(val title: String, val eventDate: String, val courseId: Int? = null)
@Serializable data class CreateCourseRequest(val code: String, val name: String, val credit: Double? = null, val department: String? = null)
@Serializable data class CreateResourceRequest(val courseId: Int, val title: String, val fileUrl: String, val resourceType: String)
@Serializable data class CreateEventRequest(val courseId: Int? = null, val title: String, val eventDate: String, val eventType: String)

@Serializable data class OkResponse(val ok: Boolean = true)
@Serializable data class ErrorResponse(val error: String)
