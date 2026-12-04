package fi.esamatti.notification2ynab.data.model

/**
 * YNAB transaction flag colors supported by the YNAB REST API v1.
 */
enum class YnabFlagColor(val apiValue: String) {
    RED("red"),
    ORANGE("orange"),
    YELLOW("yellow"),
    GREEN("green"),
    BLUE("blue"),
    PURPLE("purple");

    companion object {
        /** Parses a case-insensitive YNAB API flag color string, or returns `null` if blank/unknown. */
        fun fromApiValue(value: String?): YnabFlagColor? {
            if (value.isNullOrBlank()) return null
            val normalized = value.trim().lowercase()
            return entries.firstOrNull { it.apiValue == normalized }
        }
    }
}
