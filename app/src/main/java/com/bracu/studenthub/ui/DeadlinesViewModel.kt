package com.bracu.studenthub.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bracu.studenthub.data.ApiResult
import com.bracu.studenthub.data.EventDto
import com.bracu.studenthub.data.Repository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DeadlinesUiState(
    val loading: Boolean = true,
    val events: List<EventDto> = emptyList(),
    val error: String? = null,
    val unauthorized: Boolean = false,
    val toast: String? = null,
)

class DeadlinesViewModel(private val repo: Repository) : ViewModel() {

    private val _state = MutableStateFlow(DeadlinesUiState())
    val state: StateFlow<DeadlinesUiState> = _state.asStateFlow()

    fun refresh() {
        _state.update { it.copy(loading = it.events.isEmpty(), error = null) }
        viewModelScope.launch {
            when (val r = repo.events()) {
                is ApiResult.Success -> _state.update { it.copy(loading = false, events = r.data) }
                is ApiResult.Error -> _state.update {
                    it.copy(loading = false, error = r.message, unauthorized = r.unauthorized)
                }
            }
        }
    }

    fun delete(eventId: Int) {
        viewModelScope.launch {
            when (val r = repo.deleteEvent(eventId)) {
                is ApiResult.Success -> _state.update { s ->
                    s.copy(events = s.events.filterNot { it.id == eventId })
                }
                is ApiResult.Error -> _state.update { it.copy(toast = r.message, unauthorized = r.unauthorized) }
            }
        }
    }

    fun toastShown() {
        _state.update { it.copy(toast = null) }
    }
}
