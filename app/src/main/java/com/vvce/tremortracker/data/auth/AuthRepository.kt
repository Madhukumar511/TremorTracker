package com.vvce.tremortracker.data.auth

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

sealed interface AuthState {
    data object Loading : AuthState
    data object Unauthenticated : AuthState
    data class Authenticated(
        val userId: String,
        val email: String?,
        val displayName: String?
    ) : AuthState
}

enum class SignUpOutcome {
    SIGNED_IN,
    EMAIL_CONFIRMATION_REQUIRED
}

enum class SignInOutcome {
    SIGNED_IN,
    WRONG_PASSWORD,
    ACCOUNT_NOT_FOUND
}

/**
 * Handles Email/Password authentication backed by Supabase Auth.
 */
class AuthRepository(
    private val supabase: SupabaseClient? = SupabaseClientProvider.client
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _authState = MutableStateFlow<AuthState>(
        if (supabase == null) AuthState.Unauthenticated else AuthState.Loading
    )
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    val isSupabaseConfigured: Boolean
        get() = supabase != null

    init {
        if (supabase != null) {
            scope.launch {
                supabase.auth.sessionStatus.collect { status ->
                    _authState.value = when (status) {
                        is SessionStatus.Authenticated -> {
                            val user = status.session.user
                            val fullName = user?.userMetadata
                                ?.get("full_name")
                                ?.jsonPrimitive
                                ?.contentOrNull
                                ?: user?.userMetadata
                                    ?.get("name")
                                    ?.jsonPrimitive
                                    ?.contentOrNull
                            AuthState.Authenticated(
                                userId = user?.id.orEmpty(),
                                email = user?.email,
                                displayName = fullName
                            )
                        }
                        SessionStatus.Initializing -> AuthState.Loading
                        is SessionStatus.NotAuthenticated,
                        is SessionStatus.RefreshFailure -> AuthState.Unauthenticated
                    }
                }
            }
        }
    }

    suspend fun signInWithEmail(email: String, password: String): Result<SignInOutcome> {
        val client = supabase ?: return Result.failure(
            IllegalStateException("Supabase is not configured. Add SUPABASE_URL and SUPABASE_ANON_KEY to local.properties.")
        )
        val trimmedEmail = email.trim()
        return try {
            client.auth.signInWith(Email) {
                this.email = trimmedEmail
                this.password = password
            }
            Result.success(SignInOutcome.SIGNED_IN)
        } catch (signInError: Exception) {
            val emailExists = runCatching {
                client.postgrest.rpc(
                    function = "check_email_exists",
                    parameters = buildJsonObject { put("p_email", trimmedEmail) }
                ).decodeAs<Boolean>()
            }.getOrNull()

            when (emailExists) {
                true -> Result.success(SignInOutcome.WRONG_PASSWORD)
                false -> Result.success(SignInOutcome.ACCOUNT_NOT_FOUND)
                null -> Result.failure<SignInOutcome>(signInError).mapErrorMessage()
            }
        }
    }

    suspend fun signUpWithEmail(
        email: String,
        password: String,
        fullName: String
    ): Result<SignUpOutcome> {
        val client = supabase ?: return Result.failure(
            IllegalStateException("Supabase is not configured. Add SUPABASE_URL and SUPABASE_ANON_KEY to local.properties.")
        )
        return runCatching {
            val trimmedName = fullName.trim()
            client.auth.signUpWith(Email) {
                this.email = email.trim()
                this.password = password
                if (trimmedName.isNotEmpty()) {
                    data = buildJsonObject {
                        put("full_name", trimmedName)
                    }
                }
            }
            if (client.auth.currentSessionOrNull() != null) {
                SignUpOutcome.SIGNED_IN
            } else {
                SignUpOutcome.EMAIL_CONFIRMATION_REQUIRED
            }
        }.mapErrorMessage()
    }

    suspend fun signOut(): Result<Unit> {
        val client = supabase ?: return Result.success(Unit)
        return runCatching {
            client.auth.signOut()
        }.mapErrorMessage()
    }

    private fun <T> Result<T>.mapErrorMessage(): Result<T> = recoverCatching { throwable ->
        val raw = throwable.localizedMessage ?: ""
        val clean = when {
            raw.contains("email_provider_disabled", ignoreCase = true) ->
                "Email sign-ups are disabled on Supabase. Enable the Email provider in Supabase Authentication settings."
            raw.contains("user_already_exists", ignoreCase = true) ->
                "An account with this email already exists. Please sign in instead."
            raw.contains("invalid_credentials", ignoreCase = true) ->
                "Incorrect email or password."
            raw.contains("email_not_confirmed", ignoreCase = true) ->
                "Please confirm your email address before signing in."
            raw.contains("weak_password", ignoreCase = true) ->
                "Password is too weak. Please choose a stronger password."
            raw.contains("\nURL:", ignoreCase = true) ->
                raw.substringBefore("\nURL:").trim().ifEmpty { "Authentication failed. Please try again." }
            raw.isNotBlank() -> raw
            else -> "Authentication failed. Please try again."
        }
        throw Exception(clean, throwable)
    }
}
