package com.nottik.app

import com.nottik.app.utils.CsvFields
import org.junit.Assert.assertEquals
import org.junit.Test

class CsvFieldsTest {
    @Test fun quotesAndMultiline() {
        assertEquals("\"a,\"\"b\"\"\nc\"", CsvFields.encode("a,\"b\"\nc"))
        assertEquals("\"\"", CsvFields.encode(null))
    }
    @Test fun formulaProtection() {
        assertEquals("\"'=1+1\"", CsvFields.encode("=1+1"))
        assertEquals("\"'  @SUM(1)\"", CsvFields.encode("  @SUM(1)"))
    }
}
