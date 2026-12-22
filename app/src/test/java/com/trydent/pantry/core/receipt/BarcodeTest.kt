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

    // ---- camera scans
    @Test fun scanUpcAAndEan13NeedCheckDigit() {
        assertEquals("0049000006346", Barcode.fromScan("049000006346", upcE = false))
        assertEquals("3017620422003", Barcode.fromScan("3017620422003", upcE = false))
        assertNull(Barcode.fromScan("049000006347", upcE = false))
        assertNull(Barcode.fromScan("3017620422004", upcE = false))
    }
    @Test fun scanEan8IsPaddedAndChecked() {
        assertEquals("0000040084107", Barcode.fromScan("40084107", upcE = false))
        assertNull(Barcode.fromScan("40084108", upcE = false))
    }
    @Test fun scanUpcEExpandsToUpcA() {
        assertEquals("0049000006346", Barcode.fromScan("04963406", upcE = true))   // 049000006346
        assertEquals("0049000006346", Barcode.fromScan("496340", upcE = true))      // 6 digits: number system 0, check computed
        assertEquals("0049000006346", Barcode.fromScan("0496340", upcE = true))     // 7 digits
        assertNull(Barcode.fromScan("04963407", upcE = true))                       // wrong check digit
        assertNull(Barcode.fromScan("24963406", upcE = true))                       // number system 2 doesn't exist for UPC-E
    }
    @Test fun scanUpcEOtherEndings() {
        fun full(body11: String) = "0" + body11 + Barcode.checkDigit(body11)
        assertEquals(full("01210000345"), Barcode.fromScan("123451", upcE = true))   // last digit 0-2: d1 d2 d6 00 / 00 d3 d4 d5
        assertEquals(full("01230000045"), Barcode.fromScan("123453", upcE = true))   // 3: d1 d2 d3 00 / 000 d4 d5
        assertEquals(full("01234000005"), Barcode.fromScan("123454", upcE = true))   // 4: d1..d4 0 / 0000 d5
        assertEquals(full("01234500005"), Barcode.fromScan("123455", upcE = true))   // 5-9: d1..d5 / 0000 d6
        assertEquals(full("11234500009"), Barcode.fromScan("1123459", upcE = true))  // number system 1
    }
    @Test fun scanRejectsJunk() {
        assertNull(Barcode.fromScan("", upcE = false))
        assertNull(Barcode.fromScan("12345", upcE = false))
        assertNull(Barcode.fromScan("04900000634x", upcE = false))
        assertNull(Barcode.fromScan("12345", upcE = true))
        assertNull(Barcode.fromScan("123456789", upcE = true))
    }
    @Test fun storeLabels() {
        assertTrue(Barcode.isStoreLabel("0212345678905"))   // UPC-A number system 2 (random weight)
        assertTrue(Barcode.isStoreLabel("2012345678901"))   // EAN-13 prefix 20-29
        assertTrue(Barcode.isStoreLabel("2912345678901"))
        assertFalse(Barcode.isStoreLabel("0049000006346"))
        assertFalse(Barcode.isStoreLabel("3017620422003"))
        assertFalse(Barcode.isStoreLabel("1234"))
    }
    @Test fun receiptNormalizeIsUnchangedByScanRules() {
        assertEquals("0049000006346", Barcode.normalize("049000006340"))   // still repairs a Walmart-style zero check digit
        assertNull(Barcode.fromScan("049000006340", upcE = false))          // a camera scan is never repaired
    }
}
