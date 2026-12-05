package com.bracu.studenthub.server

import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.javatime.timestampWithTimeZone

// These objects map the tables created by Db.kt (the schema from "BRACU Student Hub Schema.sql",
// with datetime -> timestamptz).

object Users : Table("users") {
    val id = integer("user_id").autoIncrement()
    val name = varchar("name", 255).nullable()
    val email = varchar("email", 255)
    val passwordHash = varchar("password_hash", 255)
    val role = varchar("role", 50)
    val createdAt = timestampWithTimeZone("created_at").nullable()
    override val primaryKey = PrimaryKey(id)
}

object Courses : Table("courses") {
    val id = integer("course_id").autoIncrement()
    val code = varchar("course_code", 50)
    val name = varchar("course_name", 255)
    val credit = decimal("credit", 4, 1).nullable()
    val department = varchar("department", 100).nullable()
    override val primaryKey = PrimaryKey(id)
}

object Enrollments : Table("enrollments") {
    val id = integer("enrollment_id").autoIncrement()
    val userId = integer("user_id")
    val courseId = integer("course_id")
    val semester = varchar("semester", 50)
    override val primaryKey = PrimaryKey(id)
}

object Resources : Table("resources") {
    val id = integer("resource_id").autoIncrement()
    val courseId = integer("course_id")
    val uploadedBy = integer("uploaded_by")
    val title = varchar("title", 255)
    val fileUrl = varchar("file_url", 2048)
    val resourceType = varchar("resource_type", 50).nullable()
    val createdAt = timestampWithTimeZone("created_at").nullable()
    override val primaryKey = PrimaryKey(id)
}

object AcademicEvents : Table("academic_events") {
    val id = integer("event_id").autoIncrement()
    val courseId = integer("course_id").nullable()
    val createdBy = integer("created_by")
    val title = varchar("title", 255)
    val eventDate = timestampWithTimeZone("event_date")
    val eventType = varchar("event_type", 50)
    override val primaryKey = PrimaryKey(id)
}

fun ResultRow.toUser() = UserDto(this[Users.id], this[Users.name] ?: "", this[Users.email], this[Users.role])

fun ResultRow.toCourse() = CourseDto(
    this[Courses.id],
    this[Courses.code],
    this[Courses.name],
    this[Courses.credit]?.toDouble(),
    this[Courses.department],
)
