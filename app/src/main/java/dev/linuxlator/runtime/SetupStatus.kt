package dev.linuxlator.runtime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared progress of the one foreground installation. The service writes,
 * every screen can observe. Reset when the user starts a new installation.
 */
object SetupStatus {
    enum class Phase { IDLE, DOWNLOADING, EXTRACTING, PROVISIONING, STARTING, DONE, ERROR }

    data class State(
        val phase: Phase = Phase.IDLE,
        val imageId: String? = null,
        val containerId: String? = null,
        val progress: Float = 0f,
        val message: String? = null
    ) {
        val active: Boolean
            get() = phase == Phase.DOWNLOADING || phase == Phase.EXTRACTING ||
                phase == Phase.PROVISIONING || phase == Phase.STARTING
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun begin(imageId: String, message: String = "Подготовка…") {
        _state.value = State(Phase.DOWNLOADING, imageId = imageId, message = message)
    }

    fun update(
        phase: Phase,
        message: String? = null,
        progress: Float? = null,
        containerId: String? = null
    ) {
        val current = _state.value
        _state.value = current.copy(
            phase = phase,
            message = message ?: current.message,
            progress = progress ?: current.progress,
            containerId = containerId ?: current.containerId
        )
    }

    fun done(containerId: String) {
        _state.value = _state.value.copy(
            phase = Phase.DONE,
            containerId = containerId,
            progress = 1f,
            message = "Установка завершена"
        )
    }

    fun error(message: String) {
        _state.value = _state.value.copy(phase = Phase.ERROR, message = message)
    }

    fun reset() {
        if (_state.value.active) return
        _state.value = State()
    }
}
