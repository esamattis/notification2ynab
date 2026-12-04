package fi.esamatti.notification2ynab.data.model

enum class YnabFlagColor(val apiValue: String) {
    RED("red"),
    ORANGE("orange"),
    YELLOW("yellow"),
    GREEN("green"),
    BLUE("blue"),
    PURPLE("purple");

    companion object {
        fun fromApiValue(value: String?): YnabFlagColor? {
            if (value.isNullOrBlank()) return null
            val normalized = value.trim().lowercase()
            return entries.firstOrNull { it.apiValue == normalized }
        }
    }
}
