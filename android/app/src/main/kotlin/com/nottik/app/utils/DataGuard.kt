package com.nottik.app.utils

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex

/** Serializes capture, retention, configuration writes and user-requested snapshots. */
object DataGuard {
    val mutex = Mutex()
    private val signals = MutableSharedFlow<String>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val changes = signals.asSharedFlow()
    fun historyChanged() { signals.tryEmit("history") }
    fun unlocked() { signals.tryEmit("unlock") }
}
