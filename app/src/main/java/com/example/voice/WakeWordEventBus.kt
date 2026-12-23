package com.example.voice

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class WakeTriggerEvent(
    val heardPhrase: String,
    val trailingCommand: String,
    val timestampMs: Long = System.currentTimeMillis()
)

object WakeWordEventBus {
    private val _serviceRunning = MutableStateFlow(false)
    val serviceRunning: StateFlow<Boolean> = _serviceRunning.asStateFlow()

    private val _pausedForInAppAudio = MutableStateFlow(false)
    val pausedForInAppAudio: StateFlow<Boolean> = _pausedForInAppAudio.asStateFlow()

    private val _lastHeard = MutableStateFlow("")
    val lastHeard: StateFlow<String> = _lastHeard.asStateFlow()

    private val _triggers = MutableSharedFlow<WakeTriggerEvent>(extraBufferCapacity = 4)
    val triggers: SharedFlow<WakeTriggerEvent> = _triggers.asSharedFlow()

    fun setServiceRunning(running: Boolean) {
        _serviceRunning.value = running
    }

    fun setInAppAudioActive(active: Boolean) {
        _pausedForInAppAudio.value = active
    }

    fun updateLastHeard(text: String) {
        _lastHeard.value = text.take(120)
    }

    fun emitTrigger(heardPhrase: String, trailingCommand: String) {
        _triggers.tryEmit(WakeTriggerEvent(heardPhrase, trailingCommand))
    }
}
