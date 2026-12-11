package com.nottik.app

import com.nottik.app.utils.LocalClassifier
import org.junit.Assert.*
import org.junit.Test

class LocalClassifierTest {
    @Test fun bilingualAndUnknown() {
        assertEquals("finance", LocalClassifier.classify("پرداخت تراکنش بانک واریز").category)
        assertEquals("delivery", LocalClassifier.classify("package shipment courier tracking").category)
        assertEquals("other", LocalClassifier.classify("xyz 123").category)
    }
}
