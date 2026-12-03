package eu.kanade.presentation.track

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.text.ParsePosition
import java.util.Locale

/** Formats stored chapter progress without exposing binary floating-point noise to readers. */
internal fun formatLocalChapterNumber(value: Double): String =
    if (value.isFinite()) {
        BigDecimal.valueOf(value)
            .setScale(3, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString()
    } else {
        value.toString()
    }

/** Display only. The editor and tracker APIs use their own numeric inputs. */
internal fun formatTrackingNumber(value: Number, locale: Locale): String =
    NumberFormat.getNumberInstance(locale).apply {
        isGroupingUsed = false
        maximumFractionDigits = 12
    }.format(value)

internal fun formatTrackerScoreLabel(label: String, locale: Locale): String {
    // Providers can return a plain number, a localized decimal, stars or an emoji.
    val position = ParsePosition(0)
    val number = label.toBigDecimalOrNull() ?: NumberFormat.getNumberInstance()
        .apply { isGroupingUsed = false }
        .parse(label, position)?.takeIf { position.index == label.length }
    return number?.let { formatTrackingNumber(it, locale) } ?: label
}
