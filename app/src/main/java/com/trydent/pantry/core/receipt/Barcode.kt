package com.trydent.pantry.core.receipt

/** UPC / EAN helpers for barcode digits, printed on grocery receipts or read by the camera. Pure Kotlin. */
object Barcode {
    private fun digits(s: String) = s.isNotEmpty() && s.all { it in '0'..'9' }

    /** UPC-A check digit for the 11-digit [body11]. */
    fun checkDigit(body11: String): Int {
        require(body11.length == 11 && digits(body11)) { "Need 11 digits" }
        var sum = 0
        for ((i, c) in body11.withIndex()) sum += (c - '0') * (if (i % 2 == 0) 3 else 1)
        return (10 - sum % 10) % 10
    }

    /** True when the last digit of a 12 (UPC-A) or 13 (EAN-13) digit [code] is its correct check digit. */
    fun isValid(code: String): Boolean {
        if (code.length !in 12..13 || !digits(code)) return false
        val ean = code.padStart(13, '0')
        var sum = 0
        for (i in 0 until 12) sum += (ean[i] - '0') * (if (i % 2 == 0) 1 else 3)
        return ean[12] - '0' == (10 - sum % 10) % 10
    }

    /** True when the last digit of an 8-digit EAN-8 [code] is its correct check digit. */
    private fun isValidEan8(code: String): Boolean {
        if (code.length != 8 || !digits(code)) return false
        var sum = 0
        for (i in 0 until 7) sum += (code[i] - '0') * (if (i % 2 == 0) 3 else 1)
        return code[7] - '0' == (10 - sum % 10) % 10
    }

    /**
     * UPC-E ([s] is 6 or 7 digits, or 8 with number system and check digit) expanded to its 11-digit UPC-A body plus
     * check digit, or null when it isn't valid (number system other than 0/1, wrong check digit).
     */
    private fun upcEToUpcA(s: String): String? {
        if (!digits(s)) return null
        val (ns, d) = when (s.length) {
            6 -> '0' to s
            7 -> s[0] to s.substring(1)
            8 -> s[0] to s.substring(1, 7)
            else -> return null
        }
        if (ns != '0' && ns != '1') return null
        val body = ns + when (d[5]) {
            '0', '1', '2' -> "${d.substring(0, 2)}${d[5]}0000${d.substring(2, 5)}"
            '3' -> "${d.substring(0, 3)}00000${d.substring(3, 5)}"
            '4' -> "${d.substring(0, 4)}00000${d[4]}"
            else -> "${d.substring(0, 5)}0000${d[5]}"
        }
        val check = checkDigit(body)
        if (s.length == 8 && s[7] - '0' != check) return null
        return body + check
    }

    /**
     * The 13-digit code (lookup key) for digits read by a camera, or null when they are not a valid barcode:
     * UPC-A (12) and EAN-13 (13) need a correct check digit, EAN-8 is padded with zeros, and UPC-E ([upcE] true:
     * 6, 7 or 8 digits) is expanded to UPC-A. Receipts go through [normalize] instead, which also repairs misprints.
     */
    fun fromScan(digits: String, upcE: Boolean): String? {
        val s = digits.trim()
        if (s.isEmpty() || !s.all { it in '0'..'9' }) return null
        if (upcE) return upcEToUpcA(s)?.let { "0$it" }
        return when (s.length) {
            12, 13 -> if (isValid(s)) s.padStart(13, '0') else null
            8 -> if (isValidEan8(s)) s.padStart(13, '0') else null
            else -> null
        }
    }

    /**
     * True for in-store labels: UPC-A number system 2 or EAN-13 prefix 20-29 (random-weight meat, deli, produce).
     * They only mean something in the shop that printed them, so they are never looked up or remembered.
     */
    fun isStoreLabel(ean13: String): Boolean = ean13.length == 13 && (ean13.startsWith("02") || ean13[0] == '2')

    /**
     * The 13-digit EAN to look up for a number printed on a receipt line, or null when it is not worth asking
     * (misread, in-store random-weight code, produce PLU).
     */
    fun normalize(printed: String): String? {
        val s = printed.trim()
        if (!digits(s)) return null
        val upc: String = when (s.length) {
            12 -> when {
                isValid(s) -> s
                s.last() == '0' -> s.dropLast(1) + checkDigit(s.take(11))
                s[0] == '0' -> s.substring(1) + checkDigit(s.substring(1))
                else -> return null
            }
            13 -> when {
                isValid(s) -> return inStoreFree(s)
                s.startsWith("00") -> s.substring(2).let { it + checkDigit(it) }
                else -> return null
            }
            else -> return null
        }
        return inStoreFree("0$upc")
    }

    /** The EAN-13 [ean] unless it is an in-store number: UPC-A starting with 2 (random weight) or 5 or fewer significant digits (PLU). */
    private fun inStoreFree(ean: String): String? {
        if (ean.startsWith("02") || (!ean.startsWith("0") && ean[0] == '2')) return null
        if (ean.dropLast(1).trimStart('0').length <= 5) return null
        return ean
    }
}
