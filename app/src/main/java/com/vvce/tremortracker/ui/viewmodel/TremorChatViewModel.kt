package com.vvce.tremortracker.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vvce.tremortracker.TremorTrackerApp
import com.vvce.tremortracker.data.remote.ChatTurnDto
import com.vvce.tremortracker.data.remote.TremorChatRepository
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
    val usedRecordsCount: Int = 0
)

data class TremorChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val shareUserData: Boolean = false,
    val isSending: Boolean = false,
    val errorMessage: String? = null
)

class TremorChatViewModel(application: Application) : AndroidViewModel(application) {

    private val chatRepository = TremorChatRepository()
    private val aiPrivacyPrefs = (application as TremorTrackerApp).aiPrivacyPreferences
    private var nextId = 1L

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
    }

    fun sendMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || _uiState.value.isSending) return

        val currentHistory = _uiState.value.messages
            .takeLast(8)
            .map { ChatTurnDto(role = if (it.isUser) "user" else "model", text = it.text) }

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
                includeUserData = includeData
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
        _uiState.update { it.copy(messages = emptyList(), errorMessage = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}
