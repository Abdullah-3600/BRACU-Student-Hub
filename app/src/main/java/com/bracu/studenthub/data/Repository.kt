package com.bracu.studenthub.data

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import java.io.IOException
import java.net.SocketTimeoutException
import kotlin.coroutines.cancellation.CancellationException

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data class Error(val message: String, val unauthorized: Boolean = false) : ApiResult<Nothing>()
}

class Repository(private val api: ApiService, val tokens: TokenStore) {

    private val errorJson = Json { ignoreUnknownKeys = true }

    private suspend fun <T> call(authenticated: Boolean = true, block: suspend () -> T): ApiResult<T> =
        try {
            ApiResult.Success(block())
        } catch (e: HttpException) {
            ApiResult.Error(parseError(e), unauthorized = authenticated && e.code() == 401)
        } catch (e: SocketTimeoutException) {
            ApiResult.Error("The server is taking too long to respond (it may be waking up). Please try again.")
        } catch (e: IOException) {
            ApiResult.Error("Can't reach the server. Check your internet connection and try again.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ApiResult.Error(e.message ?: "Something went wrong")
        }

    private fun parseError(e: HttpException): String =
        try {
            val body = e.response()?.errorBody()?.string().orEmpty()
            errorJson.decodeFromString<ErrorResponse>(body).error
        } catch (ex: Exception) {
            "Request failed (${e.code()})"
        }

    suspend fun login(email: String, password: String) = call(authenticated = false) {
        api.login(LoginRequest(email.trim(), password)).also { tokens.save(it) }
    }

    suspend fun register(name: String, email: String, password: String) = call(authenticated = false) {
        api.register(RegisterRequest(name.trim(), email.trim(), password)).also { tokens.save(it) }
    }

    fun logout() = tokens.clear()

    suspend fun allCourses() = call { api.courses() }
    suspend fun myCourses() = call { api.myCourses() }
    suspend fun enroll(courseId: Int) = call { api.enroll(courseId) }
    suspend fun unenroll(courseId: Int) = call { api.unenroll(courseId) }
    suspend fun resources(courseId: Int) = call { api.resources(courseId) }
    suspend fun events() = call { api.events() }
    suspend fun addReminder(title: String, isoDate: String, courseId: Int?) =
        call { api.addReminder(CreateReminderRequest(title.trim(), isoDate, courseId)) }
    suspend fun deleteEvent(id: Int) = call { api.deleteEvent(id) }
}
