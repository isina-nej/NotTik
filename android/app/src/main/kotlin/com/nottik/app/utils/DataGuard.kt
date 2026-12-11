package com.nottik.app.utils

import kotlinx.coroutines.sync.Mutex

/** Serializes capture, retention, configuration writes and user-requested export snapshots. */
object DataGuard {
    val mutex = Mutex()
}
