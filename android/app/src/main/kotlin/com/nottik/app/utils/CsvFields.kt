package com.nottik.app.utils

object CsvFields {
    /** RFC 4180 quoting, with spreadsheet formula injection protection. */
    fun encode(value: String?): String {
        val raw = value.orEmpty()
        val first = raw.trimStart().firstOrNull()
        val safe = if (first in listOf('=', '+', '-', '@') ||
            raw.startsWith("\t") || raw.startsWith("\r") || raw.startsWith("\n")) "'$raw" else raw
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }
}
