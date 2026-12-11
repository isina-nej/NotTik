package com.nottik.app.utils

object RetentionPolicy {
    // Unknown or missing settings must never cause destructive cleanup.
    fun days(value: String?): Int? = when (value) {
        "RetentionPeriod.days7" -> 7
        "RetentionPeriod.days30" -> 30
        "RetentionPeriod.days90" -> 90
        "RetentionPeriod.forever" -> null
        else -> null
    }
}
