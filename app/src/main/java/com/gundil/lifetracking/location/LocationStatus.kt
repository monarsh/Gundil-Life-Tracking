package com.gundil.lifetracking.location

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Live status of the sharing service, shown in Settings to help find location problems. */
object LocationStatus {
    data class State(
        val running: Boolean = false,
        val lastFixAt: Long = 0L,
        val lastAccuracyM: Float = 0f,
        val lastSentAt: Long = 0L,
        val lastError: String? = null,
        val powerMode: String = "",
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    fun update(change: (State) -> State) { _state.value = change(_state.value) }
}
