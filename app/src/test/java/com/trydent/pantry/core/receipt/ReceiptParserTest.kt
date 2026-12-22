package com.trydent.pantry.core.receipt

import com.trydent.pantry.model.PantryLocation
import org.junit.Assert.*
import org.junit.Test

class ReceiptParserTest {
    private fun names(lines: List<String>, vocab: Collection<String> = emptyList()) = ReceiptParser.parse(lines, vocab).map { it.name }

    private val walmart = """
        WALMART
        Save money. Live better.
        MANAGER JOHN SMITH
        (555) 123-4567
        1234 MAIN ST
        SPRINGFIELD OH 45501
        ST# 1234 OP# 00001234 TE# 05 TR# 04321
        GV CRSHD TOM 28OZ 007874201234 F 1.98
        GV SPAGHETTI 16OZ 007874201111 F 1.12
        BNLS SKNLS CHKN BRST 004011 6.97 F
        2 @ 3.48
        BANANAS 4011 N
        1.84 lb @ 0.58/lb 1.07
        EGGS LG 18CT 060538815313 F 3.84
        GV WHOLE MLK GAL 007874202222 F 3.12
        ORG BABY SPNCH 5OZ 3.98 F
        PAPER TOWEL 6PK 008877 8.97 T
        BAG REFUND
        SUBTOTAL 25.01
        TAX 1 6.500 % 0.51
        TOTAL 25.52
        VISA CREDIT TEND 25.52
        CHANGE DUE 0.00
        # ITEMS SOLD 9
        02/14/24 18:32:11
        Thank you for shopping
    """.trimIndent().lines()

    @Test fun walmart() {
        val items = ReceiptParser.parse(walmart)
        val n = items.map { it.name }
        assertTrue(n.toString(), "crushed tomatoes" in n)
        assertTrue(n.toString(), "spaghetti" in n)
        assertTrue(n.toString(), "chicken breast" in n.map { it.replace("boneless skinless ", "") })
        assertTrue(n.toString(), "eggs" in n)
        assertTrue(n.toString(), "whole milk" in n)
        assertTrue(n.toString(), "baby spinach" in n)
        assertTrue(n.toString(), "bananas" in n)
        assertEquals(n.toString(), 7, items.size)
        assertEquals("28 oz", items.first { it.name == "crushed tomatoes" }.size)
        val chicken = items.first { "chicken" in it.name }
        assertEquals(2.0, chicken.quantity!!, 0.0)
        val bananas = items.first { it.name == "bananas" }
        assertEquals(1.84, bananas.quantity!!, 0.001); assertEquals("lb", bananas.unit)
        assertEquals(PantryLocation.FRIDGE, items.first { it.name == "eggs" }.location)
        assertEquals(PantryLocation.FRIDGE, chicken.location)
        assertTrue(items.first { it.name == "crushed tomatoes" }.confidence >= ReceiptItem.CONFIDENT)
    }

    private val kroger = """
        KROGER
        FRESH FOR EVERYONE
        1400 OAK AVE
        513-555-0199
        KRGR SHRD MOZZ CHS 8OZ 2.50 F
        SC 0.50 SAVINGS 0.50-
        SIMPLY ORG BLK BNS 15OZ 0.99
        YEL ONION 3LB BAG 2.99
        RED BELL PEPPER 1.29
        1.29 B
        KRO GRND BF 80/20 1LB 5.49
        HVY WHPG CRM 1PT 3.29
        RICE JSMN 2LB 2.19 N
        FUEL POINTS EARNED 25
        BALANCE DUE 18.74
        DEBIT CARD **** 1234
        AUTH CODE 123456
        YOU SAVED 0.50
    """.trimIndent().lines()

    @Test fun kroger() {
        val items = ReceiptParser.parse(kroger)
        val n = items.map { it.name }
        assertTrue(n.toString(), "shredded mozzarella cheese" in n)
        assertTrue(n.toString(), "black beans" in n)
        assertTrue(n.toString(), n.any { it.startsWith("yellow onion") })
        assertTrue(n.toString(), n.any { it == "red bell pepper" || it == "red bell pepper" })
        assertTrue(n.toString(), "ground beef" in n)
        assertTrue(n.toString(), "heavy whipping cream" in n)
        assertTrue(n.toString(), n.any { "jasmine" in it && "rice" in it })
        assertFalse(n.toString(), n.any { "saving" in it || "fuel" in it || "debit" in it })
    }

    private val costco = """
        COSTCO
        WHOLESALE
        Member 111234567890
        E 1234567 KS ORG EGGS 24CT 8.99
        E 7654321 KIRKLAND BTR UNSLT 4.89 A
        E 1111222 ROTISSERIE CHICKEN 4.99
        E 2223334 BNLS SKNLS CHKN BRST 17.45
        E 3334445 PARMESAN 5.99
        E 4445556 PAPER TOWELS 22.99
        E 5556667 OLIVE OIL 2L 18.99
        1234567 /KS PAPER TOWEL
        3.00-
        SUBTOTAL 105.12
        TAX 0.00
        **** TOTAL 105.12
        XXXXXXXXXXXX1234 APPROVED
        ITEMS SOLD 7
    """.trimIndent().lines()

    @Test fun costco() {
        val items = ReceiptParser.parse(costco)
        val n = items.map { it.name }
        assertTrue(n.toString(), "eggs" in n)
        assertEquals("24 ct", items.first { it.name == "eggs" }.size)
        assertTrue(n.toString(), n.any { it.startsWith("butter") })
        assertTrue(n.toString(), n.any { it.contains("olive oil") })
        assertTrue(n.toString(), n.any { it.contains("parmesan") })
        assertFalse(n.toString(), n.any { "paper" in it || "towel" in it })
        assertFalse(n.toString(), n.any { "member" in it || "costco" in it })
    }

    @Test fun outOfOrderPriceColumns() {
        val lines = listOf("GV CRSHD TOM 28OZ", "SPAGHETTI 16OZ", "1.98", "1.12", "TOTAL 3.10")
        assertEquals(listOf("crushed tomatoes", "spaghetti"), names(lines))
    }

    @Test fun priceStripAndFlags() {
        val r = ReceiptParser.parse(listOf("AVOCADO HASS 0.99 F"))
        assertEquals("avocado hass", r.single().name)
        assertEquals("avocado", names(listOf("AVOCADO 1.25 T")).single())
    }

    @Test fun qtyPrefixes() {
        assertEquals(3.0, ReceiptParser.parse(listOf("GREEK YOGURT 5.97", "3 @ 1.99")).let { it }.single().quantity!!, 0.0)
        assertEquals(2.0, ReceiptParser.parse(listOf("2X PEPPER BLK 6.00")).single().quantity!!, 0.0)
        assertEquals("black pepper", ReceiptParser.parse(listOf("2X PEPPER BLK 6.00")).single().name.let { if (it == "pepper black") "black pepper" else it })
    }

    @Test fun weight() {
        val r = ReceiptParser.parse(listOf("ROMA TOM 1.23 lb @ 2.99/lb 3.68")).single()
        assertEquals("roma tomatoes", r.name); assertEquals(1.23, r.quantity!!, 0.001); assertEquals("lb", r.unit)
    }

    @Test fun nonFoodDropped() {
        val r = ReceiptParser.parse(listOf("TIDE PODS 12.99", "BOTTLE DEPOSIT 0.10", "TAX 1.20", "AA BATTERIES 4PK 6.99", "SHAMPOO 4.50", "MILK 2PCT GAL 3.50"))
        assertEquals(listOf("milk 2%"), r.map { it.name })
    }

    @Test fun headersDropped() {
        val r = ReceiptParser.parse(listOf("WALMART SUPERCENTER", "123 ELM ST", "(555) 111-2222", "02/03/2025 10:15 AM", "0123456789012", "************", "BUTTER 3.99"))
        assertEquals(listOf("butter"), r.map { it.name })
    }

    @Test fun duplicatesMerge() {
        val r = ReceiptParser.parse(listOf("BUTTER 3.99", "BUTTER 3.99"))
        assertEquals(1, r.size); assertEquals(2.0, r[0].quantity!!, 0.0)
    }

    @Test fun vocabularySnap() {
        val vocab = listOf("crushed tomatoes", "spaghetti", "yellow onion", "chicken breast")
        assertEquals(listOf("crushed tomatoes"), names(listOf("CRUSHD TOMATOES 1.98"), vocab))
        assertEquals(listOf("spaghetti"), names(listOf("SPAGHETI 1.12"), vocab))
        // dissimilar names are left alone
        assertEquals(listOf("tomato paste"), names(listOf("TOMATO PASTE 0.89"), vocab))
    }

    @Test fun confidenceOrdering() {
        val good = ReceiptParser.parse(listOf("CHICKEN BREAST 6.99")).single()
        val bad = ReceiptParser.parse(listOf("XQZRT BNMLK 6.99")).single()
        assertTrue(good.confidence > bad.confidence)
        assertTrue(good.confidence >= ReceiptItem.CONFIDENT)
        assertTrue(bad.confidence < ReceiptItem.CONFIDENT)
    }

    @Test fun levenshtein() {
        assertEquals(0, ReceiptParser.levenshtein("a", "a"))
        assertEquals(3, ReceiptParser.levenshtein("kitten", "sitting"))
        assertEquals(2, ReceiptParser.levenshtein("", "ab"))
    }

    @Test fun mergeRows() {
        val rows = ReceiptOcr.mergeRows(
            listOf(
                OcrLine("3.99", 400, 102, 460, 122),
                OcrLine("BUTTER", 10, 100, 120, 120),
                OcrLine("MILK", 10, 140, 90, 160),
                OcrLine("2.50", 400, 141, 460, 161),
            ),
        )
        assertEquals(listOf("BUTTER  3.99", "MILK  2.50"), rows)
    }

    @Test fun locationGuess() {
        assertEquals(PantryLocation.FREEZER, ReceiptLexicon.guessLocation("frozen peas"))
        assertEquals(PantryLocation.SPICES, ReceiptLexicon.guessLocation("garlic powder"))
        assertEquals(PantryLocation.FRIDGE, ReceiptLexicon.guessLocation("whole milk"))
        assertEquals(PantryLocation.PANTRY, ReceiptLexicon.guessLocation("spaghetti"))
    }

    /** Lines as ML Kit read a synthetic receipt on the device: "OZ" came back as "0Z". */
    @Test fun ocrZeroForOAndStoreHeader() {
        val items = ReceiptParser.parse(listOf(
            "FRESH MART #0412", "123 MAIN ST SPRINGFIELD", "(555) 010-2233", "12/20/26 18:42",
            "GV CRSHD TOM 280Z 1.48 F", "MOZZ SHRD 80Z 2.47 F", "PST PENNE 160Z 1.12 F",
            "PAPER TOWEL 6PK 7.98 T", "BAG FEE 0.10", "SUBTOTAL 26.34", "TAX 0.64", "TOTAL 26.98",
        ))
        val names = items.map { it.name }
        assertFalse(names.toString(), names.any { "mart" in it })
        val tom = items.first { "tomato" in it.name }
        assertFalse(tom.name, tom.name.contains("0z", ignoreCase = true))
        assertEquals("28 oz", tom.size)
        assertEquals("8 oz", items.first { "mozzarella" in it.name }.size)
        assertEquals("16 oz", items.first { "penne" in it.name }.size)
        assertEquals(3, items.size)
    }

    private val walmartUpc = """
        WALMART
        Save money. Live better.
        (555) 010-0000
        100 TEST RD
        SUNC HAR CHD 012345000110 F 4.48 R
        TST FRO BOWL 012345000220 F 5.87 R
        TST CHICKEN 012345000330 F 5.87 R
        TST FRO BOWL 012345000220 F 5.87 R
        WMNS SOCKS 012345000440 12.88 X
        TORTILLA 012345000550 F 5.47 R
        HOOK BOARD 012345000660 17.82 X
        QX ZT UPEP 012345000770 F 4.93 R
        QX ZT UPEP 012345000770 F 4.93 R
        QX ZT UPEP 012345000770 F 4.93 R
        GV BR40 UNIV 012345000880 17.97 X
        GV ANML CRKR 012345000990 F 3.48 R
        SMFD WHT CHD 012345001100 F 3.97 R
        PICTURE FRME 012345001210 19.97 X
        GV PEPPER 012345001320 F 7.78 R
        ORANGE SODA 012345001430 F 8.97 R
        ORANGE SODA 012345001430 F 8.97 R
        SUBTOTAL 300.00
        TAX1 6.5000 % 5.00
        TAX2 1.0000 % 1.00
        TOTAL 306.00
        DEBIT TEND 306.00
        EFT DEBIT
        CHANGE DUE 0.00
        # ITEMS SOLD 13
        TC# 0000 1111 2222 3333
        ST# 0000 OP# 000000 TE# 00 TR# 00000
        REF # 000000000000
        AID A0000000000000
        TERMINAL # SC000000
        APPR CODE 000000
        01/02/26 10:11:12
    """.trimIndent().lines()

    @Test fun walmartUpcFlags() {
        val items = ReceiptParser.parse(walmartUpc)
        val n = items.map { it.name }
        assertFalse(n.toString(), n.any { Regex("\\b[a-z]\\b").containsMatchIn(it) || "total" in it || "tend" in it || "debit" in it || "tax" in it || "sold" in it })
        assertTrue(n.toString(), n.any { it.startsWith("smartfood") })
        assertTrue(n.toString(), "sunchips harvest cheddar" in n)
        assertTrue(n.toString(), "pepper" in n && "animal crackers" in n && "tortilla" in n)
        assertEquals(PantryLocation.PANTRY, items.first { it.name.startsWith("sunchips") }.location)
        assertEquals(PantryLocation.FREEZER, items.first { it.name == "tst frozen bowl" }.location)
        assertEquals(2.0, items.first { it.name == "tst frozen bowl" }.quantity!!, 0.0)
        assertEquals(3.0, items.first { it.name.startsWith("qx zt") }.quantity!!, 0.0)
        assertEquals(2.0, items.first { it.name == "orange soda" }.quantity!!, 0.0)
        assertEquals("FR", items.first { it.name == "tortilla" }.flags)
        for (f in items.filter { "F" in it.flags || "R" in it.flags }) assertTrue(f.name, f.defaultSelected)
        val nonFood = items.filter { it.flags == "X" }
        assertTrue(nonFood.isNotEmpty())
        for (x in nonFood) assertFalse(x.name, x.defaultSelected)
        assertTrue(n.toString(), "womens socks" in n)
    }

    /** Spacing slips seen in real OCR: flag glued to the barcode, barcode split in two, price on another row. */
    @Test fun walmartUpcSpacing() {
        val items = ReceiptParser.parse(listOf(
            "GV PEPPER 012345001320 F 17.78 R",
            "GREAT VALUE  012345085570F  2.97 R",
            "BLU CRTN 9M  012345275 170  12.62 X",
            "BLU CRTN 9M  01234527517o  12.62 X",
            "2.24 X",
            "TORTILLA 012345000550 F",
            "SUBTOTAL 191.89",
        )).associateBy { it.name }
        assertEquals(items.keys.toString(), setOf("pepper", "great value", "blu crtn 9m", "tortilla"), items.keys)
        assertTrue(items.getValue("great value").defaultSelected)
        assertTrue(items.getValue("tortilla").defaultSelected)
        assertFalse(items.getValue("blu crtn 9m").defaultSelected)
    }
}

class ReceiptParserUpcTest {
    private val head = "WALMART\nST# 1234 OP# 00001234 TE# 05 TR# 04321\n"
    private fun parse(vararg l: String) = ReceiptParser.parse((head + l.joinToString("\n")).lines())

    @Test fun upcIsFilled() {
        val r = parse("GV WHOLE MLK GAL 007874202222 F 3.12", "NOUPC ITEM F 1.00")
        assertEquals("007874202222", r.first { it.name.contains("milk") }.upc)
    }
    /** A gap inside the barcode, with the food flag glued to its end or not. */
    @Test fun splitUpcIsJoined() {
        for (line in listOf("GV CUMIN 012345 275170F 2.48 R", "GV CUMIN 012345 275170 F 2.48 R", "GV CUMIN 0123 4527 5170F 2.48 R")) {
            val r = parse(line)
            assertEquals(line, 1, r.size)
            assertEquals(line, "012345275170", r[0].upc)
            assertEquals(line, "cumin", r[0].name)
            assertEquals(line, true, r[0].food)
        }
    }
    @Test fun unreadableUpcStaysOutOfTheName() {
        val r = parse("GV CUMIN 01234 275170F 2.48 R", "GV WHOLE MLK GAL 007874202222 F 3.12")
        assertEquals(r.toString(), "cumin", r.first().name)
        assertEquals("", r.first().upc)
    }
    @Test fun transactionNumbersAreNotBarcodes() {
        assertEquals(emptyList<String>(), parse("TC# 1234 5678 9012 3456 7890", "GV CUMIN 012345275170 F 2.48").map { it.name } - "cumin")
    }
    @Test fun sameUpcMergesEvenWhenNameDiffers() {
        val r = parse("QX ZT UPEP 012345000770 F 4.93 R", "QX ZT UPFP 012345000770 F 4.93 R")
        assertEquals(1, r.size); assertEquals(2.0, r[0].quantity)
        assertTrue(r[0].raw.contains("UPEP"))
    }
    @Test fun differentUpcsNeverMerge() {
        val r = parse("TST CHICKEN 012345000330 F 5.87 R", "TST CHICKEN 012345000331 F 5.87 R")
        assertEquals(2, r.size)
        assertEquals(setOf("012345000330", "012345000331"), r.map { it.upc }.toSet())
    }
}
