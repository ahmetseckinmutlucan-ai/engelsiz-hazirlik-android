package com.engelsizhazirlik.app.ui.screens.onboarding

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.domain.model.AuthUser
import com.engelsizhazirlik.app.domain.repository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OnboardingUiState(
    val isLoading: Boolean = false,
    val statusMessage: String? = null,
    val isError: Boolean = false,
    val showEmailDialog: Boolean = false,
    val emailInput: String = "",
    val passwordInput: String = "",
    val emailError: String? = null,
    val passwordError: String? = null,
    val navigateToLibrary: Boolean = false
)

@HiltViewModel
class AuthViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val authRepository: AuthRepository
) : ViewModel() {

    val currentUser: StateFlow<AuthUser> = authRepository.currentUser.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AuthUser("local_guest", null, context.getString(R.string.guest_display_name), true)
    )

    val isCloudAvailable: Boolean = authRepository.isCloudAvailable

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    fun continueAsGuest() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, statusMessage = null, isError = false)
            authRepository.continueAsGuest()
            _uiState.value = _uiState.value.copy(isLoading = false, navigateToLibrary = true)
        }
    }

    fun signInWithGoogle() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val result = authRepository.signInWithGoogle()
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                statusMessage = result.message,
                isError = !result.success,
                navigateToLibrary = result.success
            )
        }
    }

    fun signInWithApple() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val result = authRepository.signInWithApple()
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                statusMessage = result.message,
                isError = !result.success,
                navigateToLibrary = result.success
            )
        }
    }

    fun openEmailDialog() {
        _uiState.value = _uiState.value.copy(
            showEmailDialog = true,
            emailError = null,
            passwordError = null
        )
    }

    fun dismissEmailDialog() {
        _uiState.value = _uiState.value.copy(showEmailDialog = false)
    }

    fun onEmailChanged(email: String) {
        val err = validateEmail(email)
        _uiState.value = _uiState.value.copy(emailInput = email, emailError = if (email.isBlank()) null else err)
    }

    fun onPasswordChanged(password: String) {
        val err = validatePassword(password)
        _uiState.value = _uiState.value.copy(passwordInput = password, passwordError = if (password.isBlank()) null else err)
    }

    fun submitEmailAuth(isRegister: Boolean) {
        val state = _uiState.value
        val emailErr = validateEmail(state.emailInput)
        val passErr = validatePassword(state.passwordInput)
        if (emailErr != null || passErr != null) {
            _uiState.value = state.copy(emailError = emailErr, passwordError = passErr)
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, emailError = null, passwordError = null)
            val res = if (isRegister) {
                authRepository.registerWithEmail(state.emailInput, state.passwordInput)
            } else {
                authRepository.signInWithEmail(state.emailInput, state.passwordInput)
            }
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                showEmailDialog = !res.success,
                statusMessage = res.message,
                isError = !res.success,
                navigateToLibrary = res.success
            )
        }
    }

    fun onNavigationConsumed() {
        _uiState.value = _uiState.value.copy(navigateToLibrary = false)
    }

    private fun validateEmail(raw: String): String? {
        val trimmed = raw.trim()
        return if (trimmed.isBlank() || !Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(trimmed)) {
            context.getString(R.string.auth_email_invalid)
        } else {
            null
        }
    }

    private fun validatePassword(raw: String): String? {
        return if (raw.length < 6) {
            context.getString(R.string.auth_password_invalid)
        } else {
            null
        }
    }
}
