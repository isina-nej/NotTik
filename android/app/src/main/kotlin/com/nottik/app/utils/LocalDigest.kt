package com.nottik.app.utils

import kotlin.math.ln
import kotlin.math.sqrt

/** Extractive TF-IDF ranking, not a generative model. Returns original excerpts only. */
object LocalDigest {
    data class Entry(val app: String, val text: String, val timestamp: Long)
    private val words = Regex("[\\p{L}\\p{N}]+")
    private val stop = setOf("the", "and", "you", "for", "your", "this", "that", "from",
        "است", "این", "برای", "شما", "های", "اند", "شد", "با", "از", "که", "را")
    fun select(input: List<Entry>, limit: Int = 5): List<Entry> {
        val entries = input.take(100).filter { it.text.isNotBlank() }
            .distinctBy { it.text.trim() }.map { it.copy(text = it.text.take(500)) }
        val terms = entries.map { entry ->
            words.findAll(entry.text.lowercase()).map { it.value }
                .filter { it.length >= 2 && it !in stop }.take(100).toList()
        }
        val df = mutableMapOf<String, Int>()
        terms.forEach { row -> row.toSet().forEach { word -> df[word] = (df[word] ?: 0) + 1 } }
        return entries.indices.sortedWith(compareByDescending<Int> { i ->
            val row = terms[i]
            val score = row.toSet().sumOf { word ->
                (1.0 + ln((entries.size + 1.0) / ((df[word] ?: 0) + 1.0)))
            }
            score / sqrt(row.size.coerceAtLeast(1).toDouble()) + 0.1 / (i + 1)
        }.thenByDescending { entries[it].timestamp }).take(limit.coerceIn(0, 10)).map { entries[it] }
    }
}
