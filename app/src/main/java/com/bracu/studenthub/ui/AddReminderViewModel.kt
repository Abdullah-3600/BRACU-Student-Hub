package com.bracu.studenthub.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bracu.studenthub.data.ApiResult
import com.bracu.studenthub.data.CourseDto
import com.bracu.studenthub.data.Repository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

data class AddReminderState(
    val courses: List<CourseDto> = emptyList(),
    val courseId: Int? = null,
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val saving: Boolean = false,
    val error: String? = null,
    val done: Boolean = false,
    val unauthorized: Boolean = false,
)

class AddReminderViewModel(private val repo: Repository) : ViewModel() {

    private val _state = MutableStateFlow(AddReminderState())
    val state: StateFlow<AddReminderState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            // The course list is optional; if it fails the reminder can still be saved without a course.
            val r = repo.myCourses()
            if (r is ApiResult.Success) _state.update { it.copy(courses = r.data) }
        }
    }

    fun setCourse(id: Int?) = _state.update { it.copy(courseId = id) }
    fun setDate(date: LocalDate) = _state.update { it.copy(date = date, error = null) }
    fun setTime(time: LocalTime) = _state.update { it.copy(time = time, error = null) }

    fun save(title: String) {
        val s = _state.value
        if (s.saving) return
        val date = s.date
        val time = s.time
        when {
            title.isBlank() -> fail("Enter a title")
            date == null -> fail("Pick a date")
            time == null -> fail("Pick a time")
            else -> {
                val moment = ZonedDateTime.of(date, time, ZoneId.systemDefault())
                if (moment.isBefore(ZonedDateTime.now())) {
                    fail("Pick a time in the future")
                    return
                }
                val iso = moment.toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                _state.update { it.copy(saving = true, error = null) }
                viewModelScope.launch {
                    when (val r = repo.addReminder(title, iso, s.courseId)) {
                        is ApiResult.Success -> _state.update { it.copy(saving = false, done = true) }
                        is ApiResult.Error -> _state.update {
                            it.copy(saving = false, error = r.message, unauthorized = r.unauthorized)
                        }
                    }
                }
            }
        }
    }

    private fun fail(message: String) = _state.update { it.copy(error = message) }
}
