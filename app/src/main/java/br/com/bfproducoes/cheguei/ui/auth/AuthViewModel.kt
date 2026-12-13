package br.com.bfproducoes.cheguei.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import br.com.bfproducoes.cheguei.data.repository.AuthRepository
import br.com.bfproducoes.cheguei.domain.model.UserProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AuthFormUiState(
    val isSignUpMode: Boolean = false,
    val displayName: String = "",
    val email: String = "",
    val password: String = "",
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

class AuthViewModel(
    private val authRepository: AuthRepository,
    val isFirebaseConfigured: Boolean
) : ViewModel() {

    val currentUser: StateFlow<UserProfile?> = authRepository.observeCurrentUser()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null
        )

    private val _formState = MutableStateFlow(AuthFormUiState())
    val formState: StateFlow<AuthFormUiState> = _formState.asStateFlow()

    fun toggleMode() {
        _formState.update {
            it.copy(
                isSignUpMode = !it.isSignUpMode,
                errorMessage = null
            )
        }
    }

    fun onDisplayNameChange(value: String) {
        _formState.update { it.copy(displayName = value, errorMessage = null) }
    }

    fun onEmailChange(value: String) {
        _formState.update { it.copy(email = value, errorMessage = null) }
    }

    fun onPasswordChange(value: String) {
        _formState.update { it.copy(password = value, errorMessage = null) }
    }

    fun submit() {
        val current = _formState.value
        if (current.isLoading) return

        viewModelScope.launch {
            _formState.update { it.copy(isLoading = true, errorMessage = null) }

            val result = if (current.isSignUpMode) {
                authRepository.signUp(
                    displayName = current.displayName,
                    email = current.email,
                    password = current.password
                )
            } else {
                authRepository.signIn(
                    email = current.email,
                    password = current.password
                )
            }

            result.fold(
                onSuccess = {
                    _formState.update {
                        it.copy(
                            isLoading = false,
                            password = "",
                            errorMessage = null
                        )
                    }
                },
                onFailure = { err ->
                    _formState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.localizedMessage ?: "Não foi possível autenticar."
                        )
                    }
                }
            )
        }
    }

    fun signOut() {
        authRepository.signOut()
    }

    class Factory(
        private val authRepository: AuthRepository,
        private val isFirebaseConfigured: Boolean
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AuthViewModel(authRepository, isFirebaseConfigured) as T
        }
    }
}
