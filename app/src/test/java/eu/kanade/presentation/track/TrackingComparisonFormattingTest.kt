package eu.kanade.presentation.track

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class TrackingComparisonFormattingTest {
    @Test
    fun `local dates keep the user's day for reading instants and the picker day at UTC midnight`() {
        val zone = ZoneId.of("America/Jamaica")
        val reading = Instant.parse("2026-12-03T00:15:00Z").toEpochMilli()
        val picked = Instant.parse("2026-12-03T00:00:00Z").toEpochMilli()

        assertEquals(LocalDate.of(2026, 12, 2), reading.toLocalTrackingDate(zone))
        assertEquals(LocalDate.of(2026, 12, 3), picked.toLocalTrackingDate(zone))
    }

    @Test
    fun `a day sent to a tracker is the day shown here in every time zone`() {
        val day = LocalDate.of(2026, 12, 3)
        for (zone in listOf("Pacific/Pago_Pago", "America/Jamaica", "UTC", "Asia/Tokyo", "Pacific/Kiritimati").map(ZoneId::of)) {
            val sent = day.toTrackingPickerMillis().toTrackerDateMillis(zone)
            assertEquals(day, LocalDate.ofInstant(Instant.ofEpochMilli(sent), zone))
            assertEquals(day, sent.toLocalTrackingDate(zone))
        }
    }

    @Test
    fun `comparison numbers retain decimals in a comma locale and leave numeric entry unchanged`() {
        assertEquals("12,75", formatTrackingNumber(12.75, Locale.GERMANY))
        assertEquals("12", formatTrackingNumber(12, Locale.GERMANY))
        assertEquals("54,5", formatTrackingNumber(54.5, Locale.GERMANY))
        assertEquals("12.75", formatLocalChapterNumber(12.75))
    }

    @Test
    fun `provider scores localize numeric labels and preserve provider-specific symbols`() {
        assertEquals("4,5", formatTrackerScoreLabel("4.5", Locale.GERMANY))
        assertEquals("4 ★", formatTrackerScoreLabel("4 ★", Locale.GERMANY))
        assertEquals("🙂", formatTrackerScoreLabel("🙂", Locale.GERMANY))
    }
}
