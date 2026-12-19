package com.bracu.studenthub.server

import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.Table

// ---------------------------------------------------------------------------
// v1.1 tables (faculty + reviews). Courses and Resources reuse the objects in Tables.kt.
// ---------------------------------------------------------------------------

object FacultyTable : Table("faculty") {
    val id = integer("faculty_id").autoIncrement()
    val name = varchar("name", 255)
    val department = varchar("department", 255).nullable()
    val abbreviation = varchar("abbreviation", 20).nullable()
    override val primaryKey = PrimaryKey(id)
}

object FacultyReviewTable : Table("faculty_reviews") {
    val id = integer("review_id").autoIncrement()
    val facultyId = integer("faculty_id")
    val userId = integer("user_id")
    val rating = integer("rating")
    val comment = text("comment").nullable()
    val status = varchar("status", 50)
    override val primaryKey = PrimaryKey(id)
}

// ---------------------------------------------------------------------------
// Request / response models
// ---------------------------------------------------------------------------

@Serializable
data class FeatureOk(val ok: Boolean = true)

@Serializable
data class FacultyCard(
    val id: Int,
    val name: String,
    val department: String? = null,
    val avgRating: Double? = null,
    val reviewCount: Int = 0,
    val myStatus: String? = null,
    val abbreviation: String? = null,
)

@Serializable
data class FacultyReview(
    val id: Int,
    val reviewer: String,
    val rating: Int,
    val comment: String,
    val status: String,
)

@Serializable
data class FacultyDetail(
    val faculty: FacultyCard,
    val reviews: List<FacultyReview>,
    val mine: FacultyReview? = null,
)

@Serializable
data class ReviewInput(val rating: Int, val comment: String = "")

@Serializable
data class ReviewStatusInput(val status: String)

@Serializable
data class ModerationItem(
    val id: Int,
    val facultyName: String,
    val reviewerName: String,
    val reviewerEmail: String,
    val rating: Int,
    val comment: String,
    val status: String,
)

@Serializable
data class FacultyInput(val name: String, val department: String? = null)

@Serializable
data class AdmUser(val id: Int, val name: String, val email: String, val role: String)

@Serializable
data class AdmRoleInput(val role: String)

@Serializable
data class TempPassword(val temporaryPassword: String)

@Serializable
data class ChangePasswordInput(val currentPassword: String, val newPassword: String)

@Serializable
data class AdmCourse(
    val id: Int,
    val code: String,
    val name: String,
    val credit: Double? = null,
    val department: String? = null,
)

@Serializable
data class AdmCourseInput(
    val code: String,
    val name: String,
    val credit: Double? = 3.0,
    val department: String? = null,
)

@Serializable
data class AdmResource(
    val id: Int,
    val courseId: Int,
    val courseCode: String,
    val title: String,
    val type: String,
    val url: String,
)

@Serializable
data class AdmResourceInput(
    val courseId: Int,
    val title: String,
    val type: String,
    val url: String,
)
