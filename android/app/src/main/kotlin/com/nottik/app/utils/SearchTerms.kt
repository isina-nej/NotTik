package com.nottik.app.utils

object SearchTerms {
    private val token = Regex("[\\p{L}\\p{N}\\p{M}]+")
    // Quoted literal prefixes, joined by implicit AND for both standard and enhanced FTS4 parsers.
    fun prefixQuery(input: String?): String? = input?.take(512)?.let { text ->
        token.findAll(text).take(16).map { "\"${it.value}*\"" }.toList()
            .takeIf { it.isNotEmpty() }?.joinToString(" ")
    }
}
