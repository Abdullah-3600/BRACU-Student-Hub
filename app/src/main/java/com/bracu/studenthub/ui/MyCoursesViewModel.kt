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

data class MyCoursesState(
    val loading: Boolean = true,
    val courses: List<CourseDto> = emptyList(),
    val enrolledIds: Set<Int> = emptySet(),
    val error: String? = null,
    val unauthorized: Boolean = false,
    val toast: String? = null,
)

class MyCoursesViewModel(private val repo: Repository) : ViewModel() {

    private val _state = MutableStateFlow(MyCoursesState())
    val state: StateFlow<MyCoursesState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val all = repo.allCourses()
            val mine = repo.myCourses()
            when {
                all is ApiResult.Error -> _state.update {
                    it.copy(loading = false, error = all.message, unauthorized = all.unauthorized)
                }
                mine is ApiResult.Error -> _state.update {
                    it.copy(loading = false, error = mine.message, unauthorized = mine.unauthorized)
                }
                all is ApiResult.Success && mine is ApiResult.Success -> _state.update {
                    it.copy(loading = false, courses = all.data, enrolledIds = mine.data.map { c -> c.id }.toSet())
                }
            }
        }
    }

    /** Updates the checkbox right away and rolls back if the server refuses. */
    fun toggle(courseId: Int, enrolled: Boolean) {
        _state.update { it.copy(enrolledIds = if (enrolled) it.enrolledIds + courseId else it.enrolledIds - courseId) }
        viewModelScope.launch {
            val r = if (enrolled) repo.enroll(courseId) else repo.unenroll(courseId)
            if (r is ApiResult.Error) {
                _state.update {
                    it.copy(
                        enrolledIds = if (enrolled) it.enrolledIds - courseId else it.enrolledIds + courseId,
                        toast = r.message,
                        unauthorized = r.unauthorized,
                    )
                }
            }
        }
    }

    fun toastShown() {
        _state.update { it.copy(toast = null) }
    }
}
