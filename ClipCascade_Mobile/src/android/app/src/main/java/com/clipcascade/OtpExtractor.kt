// android\app\src\main\java\com\clipcascade\OtpExtractor.kt
package com.clipcascade

/** Finds a one-time code in notification text. Pure logic, no Android types. */
object OtpExtractor {
    private val keywords = Regex(
        "\\b(otp|2fa|one[- ]?time|passcode|verification|verifica|verify|codice|code|c[oó]digo|" +
            "pin|monouso|authentication|autenticazione)\\b",
        RegexOption.IGNORE_CASE
    )
    // 123456, 123-456, 123 456, G-123456
    private val candidate = Regex("(?<![\\w@]|\\d[.,:/+-])(?:[A-Z]-)?(\\d{3}[- ]\\d{3}|\\d{4,8})(?![\\w@]|[.,:/]\\d|-\\d)")

    fun extract(text: String): String? {
        if (!keywords.containsMatchIn(text)) return null
        val codes = candidate.findAll(text).map { it.groupValues[1].replace(Regex("[- ]"), "") }
            .filter { it.length in 4..8 }
            .toList()
        if (codes.isEmpty()) return null
        // Six digits is by far the most common length, then four and eight.
        val preference = listOf(6, 8, 4, 5, 7)
        return codes.minByOrNull { preference.indexOf(it.length) }
    }
}
