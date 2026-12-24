package com.taskmind.ui.capture

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskmind.core.Missed
import com.taskmind.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** "Did I miss anything?" (v1.50). See [com.taskmind.capture.MissedMessages]. */
class MissedViewModel(private val container: AppContainer) : ViewModel() {

    data class State(
        val loading: Boolean = true,
        val picks: List<Missed.Pick> = emptyList(),
        val message: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val picks = runCatching { container.missedMessages.find() }.getOrDefault(emptyList())
            _state.update { it.copy(loading = false, picks = picks) }
        }
    }

    /** Off the screen at once; back again if it could not be added. */
    fun add(pick: Missed.Pick) {
        val before = _state.value.picks
        _state.update { it.copy(picks = it.picks - pick) }
        viewModelScope.launch {
            val ok = runCatching { container.missedMessages.add(pick) }.getOrDefault(false)
            _state.update { s ->
                if (ok) {
                    s.copy(message = "On your list")
                } else {
                    s.copy(picks = before.filter { it == pick || it in s.picks }, message = "That could not be added")
                }
            }
        }
    }

    fun dismiss(pick: Missed.Pick) {
        container.missedMessages.decide(pick.message.id)
        _state.update { it.copy(picks = it.picks - pick) }
    }

    fun dismissAll() {
        container.missedMessages.decideAll(_state.value.picks.map { it.message.id })
        _state.update { it.copy(picks = emptyList()) }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }
}
