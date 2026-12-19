package com.vvce.tremortracker.data.remote

import com.vvce.tremortracker.BuildConfig
import com.vvce.tremortracker.data.auth.SupabaseClientProvider
import com.vvce.tremortracker.data.local.PendingCloudSyncPreferences
import com.vvce.tremortracker.data.repository.TremorRepository
import io.github.jan.supabase.auth.auth
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class ChatTurnDto(
    val role: String,
    val text: String
)

@Serializable
private data class GeminiChatRequest(
    val message: String,
    val history: List<ChatTurnDto>,
    val includeUserData: Boolean
)

@Serializable
data class GeminiChatResponse(
    val reply: String,
    val usedRecordsCount: Int = 0
)

@Serializable
private data class EdgeErrorResponse(
    val error: String? = null
)

/**
 * Calls the server-side Supabase Edge Function `gemini-chat`.
 * The Gemini API key is stored only in Supabase Edge Function Secrets and is never shipped in the APK.
 */
class TremorChatRepository {

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val httpClient by lazy { HttpClient(Android) }
        private val cloudRepo by lazy { TremorCloudRepository() }
    }

    suspend fun sendMessage(
        message: String,
        history: List<ChatTurnDto>,
        includeUserData: Boolean,
        repository: TremorRepository? = null,
        pendingPrefs: PendingCloudSyncPreferences? = null
    ): Result<GeminiChatResponse> {
        val supabase = SupabaseClientProvider.client
            ?: return Result.failure(IllegalStateException("Supabase is not configured."))

        val accessToken = supabase.auth.currentSessionOrNull()?.accessToken
            ?: return Result.failure(IllegalStateException("Please sign in again to use Tracker AI."))

        // Ensure any local deletes, clear-all, or offline saves reach Supabase before AI queries live records
        if (includeUserData && pendingPrefs != null) {
            cloudRepo.flushPendingOperations(repository, pendingPrefs)
        }

        val endpoint = "${BuildConfig.SUPABASE_URL.trimEnd('/')}/functions/v1/gemini-chat"
        val payload = GeminiChatRequest(
            message = message,
            history = history,
            includeUserData = includeUserData
        )

        return runCatching {
            val response = httpClient.post(endpoint) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                header("apikey", BuildConfig.SUPABASE_ANON_KEY)
                setBody(json.encodeToString(payload))
            }

            val rawBody = response.bodyAsText()
            if (!response.status.isSuccess()) {
                val parsedError = runCatching {
                    json.decodeFromString<EdgeErrorResponse>(rawBody).error
                }.getOrNull()
                throw IllegalStateException(
                    parsedError ?: "Tracker AI error (${response.status.value})."
                )
            }

            json.decodeFromString<GeminiChatResponse>(rawBody)
        }
    }
}
