package com.bracu.studenthub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bracu.studenthub.data.ApiResult
import com.bracu.studenthub.data.Repository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface AuthState {
    data object Idle : AuthState
    data object Loading : AuthState
    data object Success : AuthState
    data class Error(val message: String) : AuthState
}

class AuthViewModel(private val repo: Repository) : ViewModel() {

    private val _state = MutableStateFlow<AuthState>(AuthState.Idle)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    fun login(email: String, password: String) {
        if (email.isBlank() || password.isEmpty()) {
            _state.value = AuthState.Error("Enter your email and password")
            return
        }
        launchAuth { repo.login(email, password) }
    }

    fun register(name: String, email: String, password: String) {
        when {
            name.isBlank() -> _state.value = AuthState.Error("Enter your full name")
            email.isBlank() -> _state.value = AuthState.Error("Enter your email")
            password.length < 8 -> _state.value = AuthState.Error("Password must be at least 8 characters")
            else -> launchAuth { repo.register(name, email, password) }
        }
    }

    fun clearError() {
        if (_state.value is AuthState.Error) _state.value = AuthState.Idle
    }

    private fun launchAuth(block: suspend () -> ApiResult<*>) {
        if (_state.value is AuthState.Loading) return
        _state.value = AuthState.Loading
        viewModelScope.launch {
            _state.value = when (val r = block()) {
                is ApiResult.Success -> AuthState.Success
                is ApiResult.Error -> AuthState.Error(r.message)
            }
        }
    }
}
