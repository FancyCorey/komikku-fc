package eu.kanade.tachiyomi.data.track.comick

import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.track.comick.ComickApi.Companion.putRating
import eu.kanade.tachiyomi.data.track.comick.ComickApi.Companion.toProgressNumber
import eu.kanade.tachiyomi.data.track.comick.dto.ComickLibraryEntry
import eu.kanade.tachiyomi.data.track.comick.dto.ComickLibraryEntryItem
import eu.kanade.tachiyomi.data.track.comick.dto.ComickSearchResult
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.File

// KMK: Comick's data mapping, checked against comick.dev/docs/library and docs/mihon.
class ComickMappingTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `resuming an existing entry preserves the original chapter label and score`() {
        val entry = ComickLibraryEntry(ComickLibraryEntryItem("abcdEFGH", "Title", 1))
        val track = entry.toTrack(TRACKER_ID)
        ComickApi.libraryPatch(track, statusOnly = true).keys shouldBe setOf("status")
        ComickApi.libraryPatch(track, statusOnly = false).keys shouldBe setOf("status", "rating", "progress")
    }

    @Test
    fun `HIDs turn into numbers and back without loss, matching Mihon`() {
        listOf("abcdEFGH", "AAAAAAAA", "________", "0-9_aZ-z").forEach { hid ->
            hid.asHidToLong().toHid() shouldBe hid
        }
        "AAAAAAAA".asHidToLong() shouldBe 0L
        "________".asHidToLong() shouldBe (1L shl 48) - 1
        assertThrows(IllegalArgumentException::class.java) { "short".asHidToLong() }
        assertThrows(IllegalArgumentException::class.java) { (1L shl 48).toHid() }
        assertThrows(IllegalArgumentException::class.java) { (-1L).toHid() }
    }

    @Test
    fun `only real HIDs are looked up by ID`() {
        Comick.isHid("abcdEFGH") shouldBe true
        Comick.isHid("abc") shouldBe false
        Comick.isHid("abcdEFGH1") shouldBe false
        Comick.isHid("abcd/FGH") shouldBe false
    }

    @Test
    fun `the five reading statuses match Comick's numbers both ways`() {
        mapOf(
            Comick.READING to 1,
            Comick.COMPLETED to 2,
            Comick.ON_HOLD to 3,
            Comick.DROPPED to 4,
            Comick.PLAN_TO_READ to 5,
        ).forEach { (status, api) ->
            status.toApiListStatus() shouldBe api
            api.toLong().fromApiListStatus() shouldBe status
        }
    }

    @Test
    fun `ratings are whole numbers from 1 to 10, and no score clears it`() {
        fun rating(score: Double) = buildJsonObject { putRating(score) }["rating"]

        rating(0.0) shouldBe JsonNull
        rating(7.0)?.jsonPrimitive?.content shouldBe "7"
        rating(10.0)?.jsonPrimitive?.content shouldBe "10"
        rating(12.0)?.jsonPrimitive?.content shouldBe "10"
        // A decimal score imported from Comick is left as it is there.
        rating(7.5) shouldBe null
    }

    @Test
    fun `progress is sent as a plain chapter number`() {
        0.0.toProgressNumber() shouldBe "0"
        12.0.toProgressNumber() shouldBe "12"
        12.5.toProgressNumber() shouldBe "12.5"
        12.345.toProgressNumber() shouldBe "12.35"
    }

    @Test
    fun `a library entry reads progress, rating and status`() {
        val entry = json.decodeFromString<ComickLibraryEntry>(
            """{"data":{"hid":"abcdEFGH","title":"Title","status":3,"progress":{"number":"41.5"},"rating":8}}""",
        ).toTrack(TRACKER_ID)

        entry.remote_id shouldBe "abcdEFGH".asHidToLong()
        entry.status shouldBe Comick.ON_HOLD
        entry.last_chapter_read shouldBe 41.5
        entry.score shouldBe 8.0
    }

    @Test
    fun `a library entry with no or unreadable progress and no rating starts at zero`() {
        listOf(
            """{"data":{"hid":"abcdEFGH","title":"Title","status":5,"progress":null,"rating":null}}""",
            """{"data":{"hid":"abcdEFGH","title":"Title","status":5,"progress":{"number":"Extra"}}}""",
            """{"data":{"hid":"abcdEFGH","title":"Title","status":5}}""",
        ).forEach { body ->
            val entry = json.decodeFromString<ComickLibraryEntry>(body).toTrack(TRACKER_ID)
            entry.last_chapter_read shouldBe 0.0
            entry.score shouldBe 0.0
        }
    }

    @Test
    fun `a search result with an unknown status still shows`() {
        val results = json.decodeFromString<ComickSearchResult>(
            """{"data":[
                {"hid":"abcdEFGH","title":"One","status":9,"country":"kr","url":"https://comick.dev/comic/one"},
                {"hid":"AAAAAAAB","title":"Two","year":2020,"status":2,"bayesian_rating":8.1,"url":"https://comick.dev/comic/two"}
            ]}""",
        ).data.map { it.toTrackSearch(TRACKER_ID) }

        results[0].publishing_status shouldBe ""
        results[0].publishing_type shouldBe "Manhwa"
        results[0].score shouldBe -1.0
        results[1].publishing_status shouldBe "Completed"
        results[1].start_date shouldBe "2020"
        results[1].tracking_url shouldBe "https://comick.dev/comic/two"
    }

    @Test
    fun `sign-in returns to this build only, with the permissions Komikku needs`() {
        ComickApi.REDIRECT_URI shouldBe "${BuildConfig.APPLICATION_ID}:/comick-auth"
        val callback = ComickApi.REDIRECT_URI
        ComickApi.isCallback("$callback?code=a&state=b") shouldBe true
        ComickApi.isCallback("$callback?error=access_denied") shouldBe true
        ComickApi.isCallback("$callback-extra?code=a") shouldBe false
        ComickApi.isCallback("$callback#code=a") shouldBe false
        ComickApi.isCallback("${BuildConfig.APPLICATION_ID}://comick-auth?code=a") shouldBe false
        ComickApi.isCallback("other.app:/comick-auth?code=a") shouldBe false
        ComickApi.SCOPES.split(' ').toSet() shouldBe setOf("library:read", "library:write", "offline_access")

        val manifest = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml"))
            .first { it.exists() }
            .readText()
        val filter = manifest.substringAfter("Comick requires a reverse-domain scheme").substringBefore("</intent-filter>")
        filter.contains("""<data android:scheme="${'$'}{applicationId}" />""") shouldBe true
        filter.contains("""<data android:sspPrefix="/comick-auth" />""") shouldBe true
    }

    @Test
    fun `Comick stays hidden until this build has its own sign-in ID`() {
        ComickApi.isConfigured shouldBe BuildConfig.COMICK_CLIENT_ID.isNotBlank()
    }

    private companion object {
        const val TRACKER_ID = 12L
    }
}
