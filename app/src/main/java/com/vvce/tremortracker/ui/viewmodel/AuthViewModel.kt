package com.vvce.tremortracker.ui.viewmodel

import android.app.Application
import android.util.Patterns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vvce.tremortracker.TremorTrackerApp
import com.vvce.tremortracker.data.auth.AuthState
import com.vvce.tremortracker.data.auth.SignInOutcome
import com.vvce.tremortracker.data.auth.SignUpOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AuthUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val shouldSwitchToSignUp: Boolean = false
)

class AuthViewModel(application: Application) : AndroidViewModel(application) {

    private val authRepository = (application as TremorTrackerApp).authRepository

    val authState: StateFlow<AuthState> = authRepository.authState
    val isSupabaseConfigured: Boolean = authRepository.isSupabaseConfigured

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    fun signInWithEmail(email: String, password: String) {
        val trimmedEmail = email.trim()
        if (!Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()) {
            _uiState.update { it.copy(errorMessage = "Please enter a valid email address.", infoMessage = null) }
            return
        }
        if (password.length < 6) {
            _uiState.update { it.copy(errorMessage = "Password must be at least 6 characters.", infoMessage = null) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            authRepository.signInWithEmail(trimmedEmail, password)
                .onSuccess { outcome ->
                    when (outcome) {
                        SignInOutcome.SIGNED_IN -> {
                            _uiState.update { it.copy(isLoading = false) }
                        }
                        SignInOutcome.WRONG_PASSWORD -> {
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    errorMessage = "Incorrect password. Please try again."
                                )
                            }
                        }
                        SignInOutcome.ACCOUNT_NOT_FOUND -> {
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    shouldSwitchToSignUp = true,
                                    infoMessage = "No account found for this email. Complete sign up below to create one."
                                )
                            }
                        }
                    }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = error.message) }
                }
        }
    }

    fun signUpWithEmail(email: String, password: String, fullName: String) {
        val trimmedEmail = email.trim()
        if (!Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()) {
            _uiState.update { it.copy(errorMessage = "Please enter a valid email address.", infoMessage = null) }
            return
        }
        if (password.length < 6) {
            _uiState.update { it.copy(errorMessage = "Password must be at least 6 characters.", infoMessage = null) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            authRepository.signUpWithEmail(trimmedEmail, password, fullName)
                .onSuccess { outcome ->
                    val message = when (outcome) {
                        SignUpOutcome.SIGNED_IN -> null
                        SignUpOutcome.EMAIL_CONFIRMATION_REQUIRED ->
                            "Account created! Check your inbox to confirm your email, then sign in."
                    }
                    _uiState.update { it.copy(isLoading = false, infoMessage = message) }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = error.message) }
                }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            authRepository.signOut()
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false) }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = error.message) }
                }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    fun consumeSwitchToSignUp() {
        _uiState.update { it.copy(shouldSwitchToSignUp = false) }
    }
}
