package com.nottik.app

import com.nottik.app.utils.ArchiveEntryPolicy
import org.junit.Assert.*
import org.junit.Test

class ArchiveEntryPolicyTest {
    @Test fun allowsOnlyLogicalArchiveEntries() {
        for (name in listOf("history.json", "media/large_icon_123.jpg", "app_icons/com_example.png"))
            assertTrue(name, ArchiveEntryPolicy.isAllowed(name))
        for (name in listOf("../history.json", "/history.json", "media/../file", "media/..",
            "media/.", "media/a/b.jpg", "media\\bad.jpg", "nottik_database", "media/" + "a".repeat(181)))
            assertFalse(name, ArchiveEntryPolicy.isAllowed(name))
    }
}
