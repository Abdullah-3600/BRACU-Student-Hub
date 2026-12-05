package com.bracu.studenthub.data

import com.bracu.studenthub.BuildConfig
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

interface ApiService {
    @POST("api/auth/register") suspend fun register(@Body body: RegisterRequest): AuthResponse
    @POST("api/auth/login") suspend fun login(@Body body: LoginRequest): AuthResponse

    @GET("api/courses") suspend fun courses(): List<CourseDto>
    @GET("api/me/courses") suspend fun myCourses(): List<CourseDto>
    @POST("api/me/courses/{id}") suspend fun enroll(@Path("id") id: Int): OkResponse
    @DELETE("api/me/courses/{id}") suspend fun unenroll(@Path("id") id: Int): OkResponse

    @GET("api/resources") suspend fun resources(@Query("courseId") courseId: Int): List<ResourceDto>

    @GET("api/events") suspend fun events(): List<EventDto>
    @POST("api/events") suspend fun addReminder(@Body body: CreateReminderRequest): EventDto
    @DELETE("api/events/{id}") suspend fun deleteEvent(@Path("id") id: Int): OkResponse
}

object Api {
    private val json = Json { ignoreUnknownKeys = true }

    fun create(tokens: TokenStore): ApiService {
        val client = OkHttpClient.Builder()
            // Free hosting sleeps when idle, so the first request can take a while.
            .connectTimeout(60, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val builder = chain.request().newBuilder()
                tokens.token?.let { builder.header("Authorization", "Bearer $it") }
                chain.proceed(builder.build())
            }
            .build()

        val base = BuildConfig.BASE_URL.let { if (it.endsWith("/")) it else "$it/" }
        return Retrofit.Builder()
            .baseUrl(base)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json; charset=UTF-8".toMediaType()))
            .build()
            .create(ApiService::class.java)
    }
}
