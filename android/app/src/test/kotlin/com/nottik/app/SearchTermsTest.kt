package com.nottik.app

import com.nottik.app.utils.SearchTerms
import org.junit.Assert.*
import org.junit.Test

class SearchTermsTest {
    @Test fun literalTerms() {
        assertEquals("\"سلام*\" AND \"hello*\"", SearchTerms.prefixQuery("سلام hello"))
        assertEquals("\"OR*\" AND \"x*\"", SearchTerms.prefixQuery("OR \"x\""))
        assertNull(SearchTerms.prefixQuery("!?"))
    }
}
