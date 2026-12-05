package com.bracu.studenthub.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bracu.studenthub.data.ApiResult
import com.bracu.studenthub.data.CourseDto
import com.bracu.studenthub.data.Repository
import com.bracu.studenthub.data.ResourceDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ResourcesUiState(
    val loadingCourses: Boolean = true,
    val loadingResources: Boolean = false,
    val courses: List<CourseDto> = emptyList(),
    val selectedCourseId: Int? = null,
    val resources: List<ResourceDto> = emptyList(),
    val error: String? = null,
    val unauthorized: Boolean = false,
)

class ResourcesViewModel(private val repo: Repository) : ViewModel() {

    private val _state = MutableStateFlow(ResourcesUiState())
    val state: StateFlow<ResourcesUiState> = _state.asStateFlow()

    init {
        loadCourses()
    }

    /** Loads the student's enrolled courses, then the resources of the selected one. */
    fun loadCourses() {
        _state.update { it.copy(loadingCourses = it.courses.isEmpty(), error = null) }
        viewModelScope.launch {
            when (val r = repo.myCourses()) {
                is ApiResult.Success -> {
                    val courses = r.data
                    val keep = _state.value.selectedCourseId?.takeIf { id -> courses.any { it.id == id } }
                    val selected = keep ?: courses.firstOrNull()?.id
                    _state.update {
                        it.copy(
                            loadingCourses = false,
                            courses = courses,
                            selectedCourseId = selected,
                            resources = if (selected == null) emptyList() else it.resources,
                        )
                    }
                    if (selected != null) loadResources(selected)
                }
                is ApiResult.Error -> _state.update {
                    it.copy(loadingCourses = false, error = r.message, unauthorized = r.unauthorized)
                }
            }
        }
    }

    fun selectCourse(courseId: Int) {
        if (_state.value.selectedCourseId == courseId) return
        _state.update { it.copy(selectedCourseId = courseId, resources = emptyList()) }
        loadResources(courseId)
    }

    fun retry() {
        val selected = _state.value.selectedCourseId
        if (selected == null || _state.value.courses.isEmpty()) loadCourses() else loadResources(selected)
    }

    private fun loadResources(courseId: Int) {
        _state.update { it.copy(loadingResources = true, error = null) }
        viewModelScope.launch {
            when (val r = repo.resources(courseId)) {
                is ApiResult.Success -> _state.update {
                    // Ignore the answer if the student already picked another course.
                    if (it.selectedCourseId == courseId) it.copy(loadingResources = false, resources = r.data) else it
                }
                is ApiResult.Error -> _state.update {
                    it.copy(loadingResources = false, error = r.message, unauthorized = r.unauthorized)
                }
            }
        }
    }
}
