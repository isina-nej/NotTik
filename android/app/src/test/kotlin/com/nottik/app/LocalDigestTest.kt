package com.nottik.app

import com.nottik.app.utils.LocalDigest
import org.junit.Assert.*
import org.junit.Test

class LocalDigestTest {
    @Test fun preservesOriginalTextAndDeduplicates() {
        val input = listOf(LocalDigest.Entry("A", "hello world", 3), LocalDigest.Entry("B", "hello world", 2),
            LocalDigest.Entry("A", "different original message", 1), LocalDigest.Entry("B", "", 0))
        val selected = LocalDigest.select(input)
        assertEquals(2, selected.size)
        assertTrue(selected.all { it in input })
        assertTrue(LocalDigest.select(emptyList()).isEmpty())
    }
}
