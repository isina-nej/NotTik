package com.nottik.app.utils

object SearchTerms {
    private val token = Regex("[\\p{L}\\p{N}\\p{M}]+")
    // Only literal words become MATCH syntax. No user-supplied FTS operators.
    fun prefixQuery(input: String?): String? = input?.take(512)?.let { text ->
        token.findAll(text).take(16).map { "\"${it.value}*\"" }.toList()
            .takeIf { it.isNotEmpty() }?.joinToString(" AND ")
    }
}
