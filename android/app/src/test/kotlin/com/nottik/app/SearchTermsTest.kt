package com.nottik.app

import com.nottik.app.utils.SearchTerms
import org.junit.Assert.*
import org.junit.Test

class SearchTermsTest {
    @Test fun literalTerms() {
        assertEquals("\"سلام*\" \"hello*\"", SearchTerms.prefixQuery("سلام hello"))
        assertEquals("\"OR*\" \"x*\"", SearchTerms.prefixQuery("OR \"x\""))
        assertNull(SearchTerms.prefixQuery("!?"))
    }
}
