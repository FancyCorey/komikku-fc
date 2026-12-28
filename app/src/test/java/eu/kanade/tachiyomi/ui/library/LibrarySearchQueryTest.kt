package eu.kanade.tachiyomi.ui.library

import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

class LibrarySearchQueryTest {
    private val categories = listOf(
        Category(1, "Reading", 0, 0, false),
        Category(2, "Current", 0, 0, false, parentId = 1),
        Category(3, "Archive", 0, 0, false),
        Category(4, "Read", 0, 0, false),
        Category(5, "Unread", 0, 0, false),
    )
    private val categoryPaths = LibrarySearchQuery.categoryPaths(categories)

    @Test
    fun `parses aliases and leaves ordinary search text`() {
        val query = LibrarySearchQuery.parse("dragon cat:\"Reading\" track:local state:reading")

        query.textQuery shouldBe "dragon"
        query.categories.single().value shouldBe "Reading"
        query.trackers.single().value shouldBe "local"
        query.statuses.single().value shouldBe "reading"
        query.requiresLocalTrackingLookup shouldBe true
        LibrarySearchQuery.parse("dragon category:Read").requiresLocalTrackingLookup shouldBe false
    }

    @Test
    fun `category parent matches nested category and preserves exclusion`() {
        LibrarySearchQuery.matchesCategories(
            terms = listOf(LibrarySearchQuery.Term("Reading", excluded = false)),
            mangaCategoryIds = listOf(2),
            categoryPaths = categoryPaths,
        ) shouldBe true

        LibrarySearchQuery.matchesCategories(
            terms = listOf(LibrarySearchQuery.Term("Read", excluded = false)),
            mangaCategoryIds = listOf(5),
            categoryPaths = categoryPaths,
        ) shouldBe false

        LibrarySearchQuery.matchesCategories(
            terms = listOf(LibrarySearchQuery.Term("Archive", excluded = true)),
            mangaCategoryIds = listOf(2),
            categoryPaths = categoryPaths,
        ) shouldBe true
    }

    @Test
    fun `local tracker and status aliases match device-local work`() {
        LibrarySearchQuery.matchesTrackers(
            terms = listOf(LibrarySearchQuery.Term("device", excluded = false)),
            externalTrackers = emptySet(),
            hasLocalTracking = true,
        ) shouldBe true
        LibrarySearchQuery.matchesStatuses(
            terms = listOf(LibrarySearchQuery.Term("reading", excluded = false)),
            externalStatuses = setOf("Rereading"),
            localStatus = null,
        ) shouldBe false
        LibrarySearchQuery.matchesStatuses(
            terms = listOf(LibrarySearchQuery.Term("reading", excluded = false)),
            externalStatuses = setOf("Plan to read"),
            localStatus = null,
        ) shouldBe false
        LibrarySearchQuery.matchesStatuses(
            terms = listOf(LibrarySearchQuery.Term("complete", excluded = false)),
            externalStatuses = emptySet(),
            localStatus = "COMPLETED",
        ) shouldBe true
    }

    @Test
    fun `local tracking lookup uses one bulk source read`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val work = LocalTrackedWork(
            id = "work-1",
            title = "Title",
            normalizedTitle = "title",
            status = LocalTrackedWorkStatus.READING,
            lastChapterSource = null,
            lastChapterNumber = null,
            lastChapterUrl = null,
            lastChapterLabel = null,
            lastProgressAt = null,
            createdAt = 1L,
            updatedAt = 1L,
        )
        coEvery { repository.getAllWorksAsFlow() } returns flowOf(listOf(work))
        coEvery { repository.getAllSources() } returns listOf(
            LocalTrackedWorkSource(
                workId = work.id,
                source = 42L,
                url = "/title",
                title = work.title,
                confidence = 100,
                confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )

        LibraryLocalTrackingSearch(repository).findByManga(setOf(42L to "/title"))[(42L to "/title")] shouldBe work
        coVerify(exactly = 1) { repository.getAllSources() }
        coVerify(exactly = 0) { repository.getSources(any()) }
    }
}
