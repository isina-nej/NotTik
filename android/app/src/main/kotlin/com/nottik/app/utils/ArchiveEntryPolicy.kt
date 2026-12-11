package com.nottik.app.utils

object ArchiveEntryPolicy {
    private val mediaName = Regex("(media|app_icons)/[A-Za-z0-9_.-]{1,180}")

    fun isAllowed(name: String): Boolean =
        (name == "history.json" || mediaName.matches(name)) &&
            name.split('/').none { it == "." || it == ".." }
}
