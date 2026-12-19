package com.vvce.tremortracker.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vvce.tremortracker.TremorTrackerApp
import com.vvce.tremortracker.data.remote.ChatTurnDto
import com.vvce.tremortracker.data.remote.TremorChatRepository
import com.vvce.tremortracker.data.repository.TremorRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatMessage(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val usedRecordsCount: Int = 0,
    val isSystemNotice: Boolean = false
)

data class TremorChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val shareUserData: Boolean = false,
    val isSending: Boolean = false,
    val errorMessage: String? = null
)

class TremorChatViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as TremorTrackerApp
    private val chatRepository = TremorChatRepository()
    private val tremorRepository = TremorRepository(app.database.testSessionDao())
    private val aiPrivacyPrefs = app.aiPrivacyPreferences
    private val pendingPrefs = app.pendingCloudSyncPreferences
    private var nextId = 1L

    // Messages with id <= contextCutoffMessageId belong to an older History snapshot and are never sent back to Gemini
    private var contextCutoffMessageId = 0L
    private var observedSessionIds: Set<Long>? = null

    private val _uiState = MutableStateFlow(
        TremorChatUiState(shareUserData = aiPrivacyPrefs.shareHistoryEnabled.value)
    )
    val uiState: StateFlow<TremorChatUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            aiPrivacyPrefs.shareHistoryEnabled.collect { allowed ->
                _uiState.update { it.copy(shareUserData = allowed) }
            }
        }

        viewModelScope.launch {
            tremorRepository.getAllSessions().collect { sessions ->
                val currentIds = sessions.map { it.id }.toSet()
                val prev = observedSessionIds
                observedSessionIds = currentIds
                if (prev == null) return@collect

                val removed = prev - currentIds
                val added = currentIds - prev
                if (removed.isNotEmpty()) {
                    _uiState.update { state ->
                        val hasPriorChat = state.messages.any { !it.isSystemNotice && it.id > contextCutoffMessageId }
                        if (!hasPriorChat) {
                            contextCutoffMessageId = state.messages.lastOrNull()?.id ?: contextCutoffMessageId
                            state
                        } else {
                            val notice = ChatMessage(
                                id = nextId++,
                                isUser = false,
                                text = "History updated — deleted tests removed from AI context",
                                isSystemNotice = true
                            )
                            contextCutoffMessageId = notice.id
                            state.copy(messages = state.messages + notice)
                        }
                    }
                } else if (added.isNotEmpty()) {
                    // New test recorded: advance cutoff so stale "no tests yet" turns are dropped cleanly
                    contextCutoffMessageId = _uiState.value.messages.lastOrNull()?.id ?: contextCutoffMessageId
                }
            }
        }
    }

    fun sendMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || _uiState.value.isSending) return

        val currentHistory = buildBoundedChatHistory(
            messages = _uiState.value.messages,
            cutoffMessageId = contextCutoffMessageId,
            maxTurns = 4
        )

        val userMsg = ChatMessage(id = nextId++, isUser = true, text = text)
        val includeData = _uiState.value.shareUserData

        _uiState.update {
            it.copy(
                messages = it.messages + userMsg,
                isSending = true,
                errorMessage = null
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            chatRepository.sendMessage(
                message = text,
                history = currentHistory,
                includeUserData = includeData,
                repository = tremorRepository,
                pendingPrefs = pendingPrefs
            ).onSuccess { res ->
                val aiMsg = ChatMessage(
                    id = nextId++,
                    isUser = false,
                    text = res.reply,
                    usedRecordsCount = res.usedRecordsCount
                )
                _uiState.update {
                    it.copy(
                        messages = it.messages + aiMsg,
                        isSending = false
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSending = false,
                        errorMessage = err.localizedMessage ?: "Failed to reach Tracker AI."
                    )
                }
            }
        }
    }

    fun clearChat() {
        if (_uiState.value.isSending) return
        contextCutoffMessageId = nextId - 1
        observedSessionIds = null
        _uiState.update { it.copy(messages = emptyList(), errorMessage = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}

internal fun buildBoundedChatHistory(
    messages: List<ChatMessage>,
    cutoffMessageId: Long,
    maxTurns: Int = 4
): List<ChatTurnDto> = messages
    .asSequence()
    .filter { !it.isSystemNotice && it.id > cutoffMessageId }
    .toList()
    .takeLast(maxTurns)
    .map { ChatTurnDto(role = if (it.isUser) "user" else "model", text = it.text) }
