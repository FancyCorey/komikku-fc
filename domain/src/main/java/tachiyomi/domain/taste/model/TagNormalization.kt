package tachiyomi.domain.taste.model

import java.util.Locale

// KMK -->
/**
 * Centralized tag normalization shared by scoring, filter mapping, and cache key generation.
 *
 * Steps:
 * 1. Lowercase using ROOT locale.
 * 2. Replace non-alphanumeric characters with spaces.
 * 3. Collapse multiple spaces.
 * 4. Trim.
 *
 * Example: "Sci-Fi" -> "sci fi", "Girls Love" -> "girls love"
 */
fun String.normalizeTag(): String {
    // Runs for every tag of every manga that is scored, so it goes through the text once instead of using regexes.
    val lower = lowercase(Locale.ROOT)
    val normalized = StringBuilder(lower.length)
    var index = 0
    var separated = false
    while (index < lower.length) {
        val codePoint = lower.codePointAt(index)
        index += Character.charCount(codePoint)
        if (Character.isLetter(codePoint) || isNumber(codePoint)) {
            if (separated && normalized.isNotEmpty()) normalized.append(' ')
            separated = false
            normalized.appendCodePoint(codePoint)
        } else {
            separated = true
        }
    }
    return normalized.toString()
}

/** Also true for numbers that aren't digits, such as Ⅱ and ², unlike [Character.isDigit]. */
private fun isNumber(codePoint: Int): Boolean = when (Character.getType(codePoint).toByte()) {
    Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
    else -> false
}
// KMK <--
