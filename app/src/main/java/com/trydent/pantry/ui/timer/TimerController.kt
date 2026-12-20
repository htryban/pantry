package com.trydent.pantry.ui.timer

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class TimerItem(
    val id: Int,
    val label: String,
    val totalMs: Long,
    /** Wall-clock (System.currentTimeMillis) time the timer ends. */
    val endAt: Long,
    val ringing: Boolean = false,
) {
    fun remainingMs(now: Long = System.currentTimeMillis()) = (endAt - now).coerceAtLeast(0)
}

/** Process-wide timer state shared by the UI and [TimerService]. */
object TimerController {
    private val _timers = MutableStateFlow<List<TimerItem>>(emptyList())
    val timers: StateFlow<List<TimerItem>> = _timers.asStateFlow()
    private var nextId = 1

    @Synchronized
    fun start(context: Context, label: String, seconds: Int) {
        if (seconds <= 0) return
        val ms = seconds * 1000L
        _timers.update { it + TimerItem(nextId++, label, ms, System.currentTimeMillis() + ms) }
        ContextCompat.startForegroundService(context, Intent(context, TimerService::class.java))
    }

    /** Cancel a running timer or silence a ringing one. */
    fun remove(id: Int) = _timers.update { l -> l.filterNot { it.id == id } }

    internal fun markRinging(ids: Set<Int>) =
        _timers.update { l -> l.map { if (it.id in ids) it.copy(ringing = true) else it } }

    fun addMinute(id: Int) = _timers.update { l ->
        l.map { if (it.id == id) it.copy(endAt = maxOf(it.endAt, System.currentTimeMillis()) + 60_000, ringing = false) else it }
    }
}
