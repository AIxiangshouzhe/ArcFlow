package com.shishifanyi.classroom.service

import com.shishifanyi.classroom.asr.AsrConnectionState
import com.shishifanyi.classroom.data.db.TranscriptSegmentEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class LiveSessionState(
    val isRunning: Boolean = false,
    val isStarting: Boolean = false,
    val isStopping: Boolean = false,
    val isPaused: Boolean = false,
    val sessionId: Long? = null,
    val folderId: Long? = null,
    val courseId: Long = 1L,
    val courseName: String = "",
    val elapsedSeconds: Long = 0L,
    val asrState: AsrConnectionState = AsrConnectionState.IDLE,
    val statusMessage: String? = null,
    val audioLevel: Float = 0f,
    val interimText: String = "",
    val activeKeytermCount: Int = 0,
    val activeKeytermTokens: Int = 0,
    val segments: List<TranscriptSegmentEntity> = emptyList()
)

object SessionController {
    private val _state = MutableStateFlow(LiveSessionState())
    val state: StateFlow<LiveSessionState> = _state.asStateFlow()

    fun update(transform: (LiveSessionState) -> LiveSessionState) {
        _state.update(transform)
    }

    fun clearIdleSession() {
        _state.update { current ->
            if (current.isRunning || current.isStarting || current.isStopping) current
            else LiveSessionState()
        }
    }

    fun reset() {
        _state.value = LiveSessionState()
    }
}
