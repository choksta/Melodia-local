package com.lin0721.linmusic.feature.recognition.service

import com.lin0721.linmusic.feature.recognition.ui.RecognitionUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate

const val ACTION_OPEN_RECOGNITION_PAGE = "com.lin0721.linmusic.action.OPEN_RECOGNITION_PAGE"
const val ACTION_START_MIC_RECOGNITION = "com.lin0721.linmusic.action.START_MIC_RECOGNITION"

// 后台内录会话的唯一状态源：服务写入，识别页订阅；保留最后一次结局供通知正文点开时展示
class PlaybackRecognitionState {

    private val _state = MutableStateFlow<RecognitionUiState>(RecognitionUiState.Idle)
    val state: StateFlow<RecognitionUiState> = _state.asStateFlow()

    val isRunning: Boolean get() = _state.value is RecognitionUiState.Listening

    private val _pendingOpenResult = MutableStateFlow(false)
    val pendingOpenResult: StateFlow<Boolean> = _pendingOpenResult.asStateFlow()

    private val _pendingOpenPage = MutableStateFlow(false)
    val pendingOpenPage: StateFlow<Boolean> = _pendingOpenPage.asStateFlow()

    private val _pendingStartMicrophone = MutableStateFlow(false)
    val pendingStartMicrophone: StateFlow<Boolean> = _pendingStartMicrophone.asStateFlow()

    internal fun update(state: RecognitionUiState) {
        _state.value = state
    }

    fun requestOpenResult() {
        _pendingOpenResult.value = true
    }

    // 只允许消费一次，避免识别页重复打开同一结果
    fun consumeOpenResult(): Boolean = _pendingOpenResult.getAndUpdate { false }

    fun requestOpenPage() {
        _pendingOpenPage.value = true
    }

    fun consumeOpenPage(): Boolean = _pendingOpenPage.getAndUpdate { false }

    fun requestStartMicrophone() {
        _pendingStartMicrophone.value = true
        _pendingOpenPage.value = true
    }

    fun consumeStartMicrophone(): Boolean = _pendingStartMicrophone.getAndUpdate { false }
}
