package com.bracu.studenthub.feature

import com.bracu.studenthub.BuildConfig
import com.bracu.studenthub.StudentHubApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/** Result of a network call used by the v1.1 screens. */
sealed class FOutcome<out T> {
    data class Ok<T>(val value: T) : FOutcome<T>()
    data class Fail(val message: String, val unauthorized: Boolean = false) : FOutcome<Nothing>()
}

class RawResponse(val code: Int, val text: String, val error: String?)

/**
 * Small self-contained HTTP helper for the v1.1 screens (Faculty Reviews, Admin, Calendar).
 * It reuses the saved login token and BuildConfig.BASE_URL, so nothing else has to change.
 */
object Net {
    val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(60, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .build()
    }

    suspend fun call(app: StudentHubApp, method: String, path: String, body: String? = null): RawResponse =
        withContext(Dispatchers.IO) {
            try {
                val url = BuildConfig.BASE_URL.trimEnd('/') + "/api" + path
                val builder = Request.Builder().url(url)
                app.tokenStore.token?.let { builder.header("Authorization", "Bearer $it") }
                val payload = (body ?: "{}").toRequestBody("application/json".toMediaType())
                when (method) {
                    "GET" -> builder.get()
                    "POST" -> builder.post(payload)
                    "PUT" -> builder.put(payload)
                    "DELETE" -> builder.delete()
                    else -> throw IllegalArgumentException("Unsupported method $method")
                }
                client.newCall(builder.build()).execute().use { r ->
                    RawResponse(r.code, r.body?.string().orEmpty(), null)
                }
            } catch (e: SocketTimeoutException) {
                RawResponse(0, "", "The server is taking too long to respond (it may be waking up). Please try again.")
            } catch (e: IOException) {
                RawResponse(0, "", "Can't reach the server. Check your internet connection and try again.")
            }
        }

    /** POST raw file bytes (used for the exam schedule upload). */
    suspend fun callBytes(app: StudentHubApp, path: String, bytes: ByteArray): RawResponse =
        withContext(Dispatchers.IO) {
            try {
                val url = BuildConfig.BASE_URL.trimEnd('/') + "/api" + path
                val builder = Request.Builder().url(url)
                app.tokenStore.token?.let { builder.header("Authorization", "Bearer $it") }
                builder.post(bytes.toRequestBody("application/octet-stream".toMediaType()))
                client.newCall(builder.build()).execute().use { r ->
                    RawResponse(r.code, r.body?.string().orEmpty(), null)
                }
            } catch (e: SocketTimeoutException) {
                RawResponse(0, "", "The server is taking too long to respond. Please try again.")
            } catch (e: IOException) {
                RawResponse(0, "", "Can't reach the server. Check your internet connection and try again.")
            }
        }

    fun errorText(raw: RawResponse): String = try {
        val obj = json.parseToJsonElement(raw.text).jsonObject
        (obj["error"] ?: obj["message"])?.jsonPrimitive?.contentOrNull ?: "Request failed (${raw.code})"
    } catch (e: Exception) {
        "Request failed (${raw.code})"
    }
}

suspend inline fun <reified T> Net.fetch(
    app: StudentHubApp,
    method: String,
    path: String,
    body: String? = null,
): FOutcome<T> {
    return decodeResponse(call(app, method, path, body))
}

suspend inline fun <reified T> Net.upload(app: StudentHubApp, path: String, bytes: ByteArray): FOutcome<T> =
    decodeResponse(callBytes(app, path, bytes))

inline fun <reified T> Net.decodeResponse(raw: RawResponse): FOutcome<T> {
    val networkError = raw.error
    return when {
        networkError != null -> FOutcome.Fail(networkError)
        raw.code in 200..299 -> try {
            FOutcome.Ok(json.decodeFromString<T>(raw.text))
        } catch (e: Exception) {
            FOutcome.Fail("Unexpected response from the server")
        }
        else -> FOutcome.Fail(errorText(raw), unauthorized = raw.code == 401)
    }
}

inline fun <reified B> Net.encode(value: B): String = json.encodeToString(value)

// ---------------------------------------------------------------------------
// DTOs (mirror server/FeatureModels.kt)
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
    val reviewer: String = "USER",
    val rating: Int,
    val comment: String = "",
    val status: String = "",
)

@Serializable
data class FacultyDetail(
    val faculty: FacultyCard,
    val reviews: List<FacultyReview> = emptyList(),
    val mine: FacultyReview? = null,
)

@Serializable
data class ReviewInput(val rating: Int, val comment: String = "")

@Serializable
data class ReviewStatusInput(val status: String)

@Serializable
data class ModerationItem(
    val id: Int,
    val facultyName: String = "",
    val reviewerName: String = "",
    val reviewerEmail: String = "",
    val rating: Int,
    val comment: String = "",
    val status: String = "",
)

@Serializable
data class FacultyInput(val name: String, val department: String? = null)

@Serializable
data class AdmUser(val id: Int, val name: String = "", val email: String, val role: String)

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
    val courseCode: String = "",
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

/** Calendar reads the existing GET /api/events list; unknown fields are ignored. */
@Serializable
data class CalEvent(
    val id: Int = 0,
    val title: String = "",
    val eventDate: String = "",
    val personal: Boolean = false,
    val courseCode: String? = null,
)

@Serializable
data class ExamSlot(
    val id: Int,
    val courseId: Int,
    val courseCode: String,
    val courseName: String = "",
    val kind: String = "mid",
    val section: String = "",
    val date: String,
    val startMin: Int,
    val endMin: Int,
    val room: String = "TBA",
)

@Serializable
data class ExamPreview(
    val applied: Boolean = false,
    val kind: String = "mid",
    val exams: Int = 0,
    val courses: Int = 0,
    val newCourseCount: Int = 0,
    val newCourses: List<String> = emptyList(),
    val skipped: Int = 0,
    val firstDate: String? = null,
    val lastDate: String? = null,
    val sample: List<String> = emptyList(),
    val note: String? = null,
)

@Serializable
data class ExamSummary(
    val semester: String = "",
    val kind: String,
    val exams: Int = 0,
    val courses: Int = 0,
    val firstDate: String? = null,
    val lastDate: String? = null,
)

@Serializable
data class EnrolledCourse(
    val id: Int,
    val code: String,
    val name: String = "",
    val credit: Double? = null,
)

@Serializable
data class RatingInput(val rating: Int)

@Serializable
data class ReportInput(val reason: String = "")

@Serializable
data class RequestInput(val courseId: Int, val description: String)

@Serializable
data class RequestStatusInput(val status: String)

@Serializable
data class ResolveInput(val action: String)

@Serializable
data class MaterialRequest(
    val id: Int,
    val courseId: Int = 0,
    val courseCode: String = "",
    val description: String = "",
    val status: String = "open",
    val votes: Int = 0,
    val iVoted: Boolean = false,
    val mine: Boolean = false,
)

@Serializable
data class AdminRequest(
    val id: Int,
    val courseCode: String = "",
    val description: String = "",
    val requester: String = "",
    val votes: Int = 0,
    val status: String = "open",
)

@Serializable
data class ReportGroup(
    val resourceId: Int,
    val title: String = "",
    val url: String = "",
    val courseCode: String = "",
    val reports: Int = 0,
    val reasons: List<String> = emptyList(),
)

@Serializable
data class SemesterDto(val id: Int, val name: String, val active: Boolean = false)

@Serializable
data class SemesterInput(val name: String, val activate: Boolean = false)

@Serializable
data class HistoryCourse(val id: Int, val code: String, val name: String = "", val credit: Double? = null)

@Serializable
data class SemesterHistory(val name: String, val active: Boolean = false, val courses: List<HistoryCourse> = emptyList())

@Serializable
data class StudyGroupInput(
    val courseId: Int,
    val title: String,
    val date: String,
    val startMin: Int,
    val place: String,
    val maxMembers: Int = 6,
    val contact: String,
)

@Serializable
data class StudyGroup(
    val id: Int,
    val courseId: Int = 0,
    val courseCode: String = "",
    val title: String = "",
    val date: String = "",
    val startMin: Int = 0,
    val place: String = "",
    val members: Int = 0,
    val maxMembers: Int = 6,
    val joined: Boolean = false,
    val mine: Boolean = false,
    val creator: String = "",
    val contact: String? = null,
    val memberNames: List<String> = emptyList(),
)

@Serializable
data class ClassSlot(
    val id: Int,
    val courseId: Int,
    val courseCode: String,
    val courseName: String = "",
    val section: String = "",
    val day: Int,
    val startMin: Int,
    val endMin: Int,
    val room: String = "TBA",
    val facultyId: Int? = null,
    val facultyName: String = "",
    val facultyAbbr: String = "",
)

@Serializable
data class RoutinePreview(
    val applied: Boolean = false,
    val classes: Int = 0,
    val courses: Int = 0,
    val faculty: Int = 0,
    val rooms: Int = 0,
    val newCourses: Int = 0,
    val newFaculty: Int = 0,
    val newRooms: Int = 0,
    val skipped: Int = 0,
    val sample: List<String> = emptyList(),
    val note: String? = null,
)

@Serializable
data class RoutineSummary(
    val semester: String = "",
    val classes: Int = 0,
    val courses: Int = 0,
    val faculty: Int = 0,
    val rooms: Int = 0,
)

@Serializable
data class SectionChoice(val courseId: Int, val section: String)

@Serializable
data class SectionInput(val section: String)

@Serializable
data class PinInput(val pinned: Boolean)

@Serializable
data class Notice(
    val id: Int,
    val title: String = "",
    val body: String = "",
    val courseCode: String? = null,
    val pinned: Boolean = false,
    val postedAt: Long = 0,
    val author: String = "",
)

@Serializable
data class NoticeInput(val title: String, val body: String, val courseId: Int? = null, val pinned: Boolean = false)
