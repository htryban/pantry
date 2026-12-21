package com.trydent.pantry.core.receipt

import org.junit.Assert.*
import org.junit.Test

class BarcodeTest {
    @Test fun checkDigits() {
        assertEquals(6, Barcode.checkDigit("04900000634"))   // Coca-Cola 049000006346
        assertTrue(Barcode.isValid("049000006346"))
        assertTrue(Barcode.isValid("3017620422003"))          // Nutella
        assertFalse(Barcode.isValid("049000006347"))
    }

    @Test fun walmartZeroInPlaceOfCheck() = assertEquals("0049000006346", Barcode.normalize("049000006340"))
    @Test fun validUpcAsIs() = assertEquals("0049000006346", Barcode.normalize("049000006346"))
    @Test fun validEan13AsIs() = assertEquals("3017620422003", Barcode.normalize("3017620422003"))
    @Test fun leadingZeroBody() {
        // 12 digits whose first digit is 0 and whose check is wrong: digits 2..12 are the body.
        val body = "49000006347"
        assertEquals("0" + body + Barcode.checkDigit(body), Barcode.normalize("0$body"))
    }
    @Test fun thirteenDigitsWithLeadingZeros() {
        val body = "49000006347"
        assertEquals("0" + body + Barcode.checkDigit(body), Barcode.normalize("00$body"))
        assertNull(Barcode.normalize("1234567890123"))
    }
    @Test fun misreadIsRejected() {
        assertNull(Barcode.normalize("849000006347"))
        assertNull(Barcode.normalize("04900000634"))        // too short
        assertNull(Barcode.normalize("0490000063x6"))
        assertNull(Barcode.normalize(""))
    }
    @Test fun produceCodesAreSkipped() {
        assertNull(Barcode.normalize("000000004011"))
        assertNull(Barcode.normalize("000000094011"))
    }
    @Test fun randomWeightIsSkipped() {
        val body = "21234567890"
        assertNull(Barcode.normalize(body + Barcode.checkDigit(body)))
        assertNull(Barcode.normalize(body + "0"))
    }
}
