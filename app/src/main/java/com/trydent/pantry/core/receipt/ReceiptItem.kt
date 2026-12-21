package com.trydent.pantry.core.receipt

import com.trydent.pantry.model.PantryLocation

/**
 * One food line recovered from a grocery receipt (by [ReceiptParser] or the AI cleanup in core.ai).
 * The review screen shows these; items with [confidence] >= [CONFIDENT] can be pre-ticked.
 */
data class ReceiptItem(
    /** Plain lower-case name ("crushed tomatoes"). */
    val name: String,
    /** Count of packages, or the weight when [unit] is set (1.23 with unit "lb"). Null = unknown. */
    val quantity: Double? = null,
    /** Unit of [quantity] for weighed items ("lb", "kg", "oz"); null for plain counts. */
    val unit: String? = null,
    /** Package size as printed ("28 oz", "24 ct"); empty when absent. Suitable for PantryItem.note. */
    val size: String = "",
    val location: PantryLocation = PantryLocation.PANTRY,
    /** 0..1 how sure we are that this is a food item with a sensible name. */
    val confidence: Float = 0.5f,
    /** Original receipt text, for display when the user doubts the cleaned name. */
    val raw: String = "",
    /** Tax/eligibility flags printed on the line ("FR", "X"), upper case; empty when none. */
    val flags: String = "",
    /** Store-flag food signal on UPC-style (Walmart) receipts: true = food, false = non-food, null = no signal. */
    val food: Boolean? = null,
    /** Barcode digits as printed on the line (12-13), empty when none. */
    val upc: String = "",
) {
    /** Whether the review screen should tick this row by default. */
    val defaultSelected: Boolean get() = food ?: (confidence >= CONFIDENT)

    companion object {
        const val CONFIDENT = 0.7f
    }
}
