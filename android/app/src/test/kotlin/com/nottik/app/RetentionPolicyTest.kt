package com.nottik.app

import com.nottik.app.utils.RetentionPolicy
import org.junit.Assert.*
import org.junit.Test

class RetentionPolicyTest {
    @Test fun explicitPeriods() {
        assertEquals(7, RetentionPolicy.days("RetentionPeriod.days7"))
        assertEquals(30, RetentionPolicy.days("RetentionPeriod.days30"))
        assertEquals(90, RetentionPolicy.days("RetentionPeriod.days90"))
    }

    @Test fun missingUnknownAndForeverNeverDelete() {
        assertNull(RetentionPolicy.days(null))
        assertNull(RetentionPolicy.days("unknown"))
        assertNull(RetentionPolicy.days("RetentionPeriod.forever"))
    }
}
