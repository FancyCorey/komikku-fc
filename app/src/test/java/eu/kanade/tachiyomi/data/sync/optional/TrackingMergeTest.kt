package eu.kanade.tachiyomi.data.sync.optional

import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWork
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkList
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkSource
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkSourceProgress
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackingExclusion
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class TrackingMergeTest {
    private val main = edition(101, "/main", "Main edition")
    private val alt = edition(202, "/alt", "Alternate edition")
    private val extra = edition(303, "/extra", "Third edition")

    @Test
    fun `identical verified editions adopt the shared ID and retire the local alias`() {
        val local = snapshot(work("local", main))
        val remote = snapshot(work("shared", main))
        val first = TrackingMerge.merge(null, local, remote)
        first.conflicts shouldBe emptyList<TrackingChoice>()
        first.snapshot.works.single().id shouldBe "shared"
        first.snapshot.removed shouldBe listOf("local")

        val retry = TrackingMerge.merge(first.snapshot, snapshot(first.snapshot.works.single()), remote)
        retry.snapshot shouldBe first.snapshot
        retry.conflicts shouldBe emptyList<TrackingChoice>()
    }

    @Test
    fun `identical titles and paths on different sources are independent works`() {
        val anotherSource = main.copy(source = 999)
        val plan = TrackingMerge.merge(null, snapshot(work("a", main)), snapshot(work("b", anotherSource)))
        plan.snapshot.works.map { it.id } shouldBe listOf("a", "b")
        plan.conflicts shouldBe emptyList<TrackingChoice>()
    }

    @Test
    fun `an exact path match with unconfirmed ownership needs a choice`() {
        val suggested = main.copy(confirmation = "SUGGESTED")
        val local = snapshot(work("a", main))
        val remote = snapshot(work("b", suggested))
        val preview = TrackingMerge.merge(null, local, remote)
        val choice = preview.conflicts.single()
        choice.title shouldBe "Manga"
        choice.local.contains(main.url) shouldBe false
        choice.remote.contains(main.url) shouldBe false
        val useRemote = TrackingMerge.merge(null, local, remote, mapOf(choice.id to Pick.REMOTE))
        useRemote.conflicts shouldBe emptyList<TrackingChoice>()
        useRemote.snapshot.works.map { it.id } shouldBe listOf("b")
    }

    @Test
    fun `matching ID cannot silently replace a disjoint verified edition`() {
        val original = work("shared", main)
        val plan = TrackingMerge.merge(snapshot(original), snapshot(original), snapshot(work("shared", alt)))
        plan.conflicts.size shouldBe 1
        plan.snapshot.works.single().sources shouldBe listOf(main)
    }

    @Test
    fun `first sync needs review for different values of the same verified work`() {
        val local = snapshot(work("a", main).copy(status = "READING"))
        val remote = snapshot(work("b", main).copy(status = "COMPLETED"))
        val preview = TrackingMerge.merge(null, local, remote)
        val conflict = preview.conflicts.single()
        conflict.local.contains("Reading") shouldBe true
        conflict.remote.contains("Completed") shouldBe true
        TrackingMerge.merge(null, local, remote, mapOf(conflict.id to Pick.REMOTE)).snapshot.works.single().status shouldBe "COMPLETED"
    }

    @Test
    fun `known baseline merges status score dates and progress independently`() {
        val original = withProgress(work("shared", main), main, 30.0)
        val local = withProgress(original.copy(status = "ON_HOLD", startDate = 1000, hasStartDate = true), main, 2.0)
        val remote = original.copy(id = "other", score = 75.0, hasScore = true, finishDate = 2000, hasFinishDate = true)
        val plan = TrackingMerge.merge(snapshot(original), snapshot(local), snapshot(remote))
        val saved = plan.snapshot.works.single()
        plan.conflicts shouldBe emptyList<TrackingChoice>()
        saved.id shouldBe "shared"
        saved.status shouldBe "ON_HOLD"
        saved.lastChapterNumber shouldBe 2.0
        saved.sourceProgress.single().chapterNumber shouldBe 2.0
        saved.score shouldBe 75.0
        saved.startDate shouldBe 1000L
        saved.finishDate shouldBe 2000L
    }

    @Test
    fun `a cleared reading position survives an unrelated newer status edit`() {
        val original = withProgress(work("shared", main), main, 9.0)
        val reset = work("shared", main)
        val remote = original.copy(status = "ON_HOLD", updatedAt = 999)
        val plan = TrackingMerge.merge(snapshot(original), snapshot(reset), snapshot(remote))
        plan.conflicts shouldBe emptyList<TrackingChoice>()
        val saved = plan.snapshot.works.single()
        saved.status shouldBe "ON_HOLD"
        saved.hasLastChapterNumber shouldBe false
        saved.hasLastChapterSource shouldBe false
        saved.sourceProgress shouldBe emptyList<BackupLocalTrackedWorkSourceProgress>()
    }

    @Test
    fun `chapter numbers in different editions need an aggregate choice while both edition progresses survive`() {
        val original = work("shared", main, alt)
        val local = withProgress(original, main, 12.0)
        val remote = withProgress(original, alt, 2.0)
        val preview = TrackingMerge.merge(snapshot(original), snapshot(local), snapshot(remote))
        val choice = preview.conflicts.single()
        val resolved = TrackingMerge.merge(snapshot(original), snapshot(local), snapshot(remote), mapOf(choice.id to Pick.REMOTE))
        resolved.conflicts shouldBe emptyList<TrackingChoice>()
        val saved = resolved.snapshot.works.single()
        saved.lastChapterSource shouldBe alt.source
        saved.lastChapterNumber shouldBe 2.0
        saved.sourceProgress.map { it.chapterNumber } shouldBe listOf(12.0, 2.0)
    }

    @Test
    fun `same chapter number on different editions shows both edition names`() {
        val original = work("shared", main, alt)
        val preview = TrackingMerge.merge(
            snapshot(original),
            snapshot(withProgress(original, main, 12.0)),
            snapshot(withProgress(original, alt, 12.0)),
        )
        val choice = preview.conflicts.single()
        choice.local.contains("Chapter 12.0 · Main edition") shouldBe true
        choice.remote.contains("Chapter 12.0 · Alternate edition") shouldBe true
        choice.local.contains(main.url) shouldBe false
        choice.remote.contains(alt.url) shouldBe false
    }

    @Test
    fun `duplicate chapter and edition labels still distinguish the two editions`() {
        val sameTitle = alt.copy(title = main.title)
        val original = work("shared", main, sameTitle)
        val preview = TrackingMerge.merge(
            snapshot(original),
            snapshot(withProgress(original, main, 12.0)),
            snapshot(withProgress(original, sameTitle, 12.0)),
        )
        val choice = preview.conflicts.single()
        choice.local.contains("Edition 1") shouldBe true
        choice.remote.contains("Edition 2") shouldBe true
    }

    @Test
    fun `independent date edits that invert the range require a single choice`() {
        val original = work("shared", main)
        val local = original.copy(startDate = 200_000_000, hasStartDate = true)
        val remote = original.copy(finishDate = 100_000_000, hasFinishDate = true)
        val preview = TrackingMerge.merge(snapshot(original), snapshot(local), snapshot(remote))
        val choice = preview.conflicts.single()
        val resolved = TrackingMerge.merge(snapshot(original), snapshot(local), snapshot(remote), mapOf(choice.id to Pick.REMOTE))
        resolved.snapshot.works.single().hasStartDate shouldBe false
        resolved.snapshot.works.single().finishDate shouldBe 100_000_000L
    }

    @Test
    fun `missing remote work does not remove an unchanged or edited local work`() {
        val original = work("shared", main)
        val edited = original.copy(status = "DROPPED")
        val omitted = TrackingMerge.merge(snapshot(original), snapshot(edited), snapshot())
        val unavailable = TrackingMerge.merge(snapshot(original), snapshot(edited), null)
        omitted.snapshot shouldBe unavailable.snapshot
        omitted.snapshot.works.single().status shouldBe "DROPPED"
        omitted.snapshot.removed shouldBe emptyList<String>()
    }

    @Test
    fun `baseline work survives when both captures omit it without a tombstone`() {
        val original = withProgress(work("shared", main), main, 8.0)
        val base = snapshot(original)

        for (remote in listOf(snapshot(), null)) {
            val plan = TrackingMerge.merge(base, snapshot(), remote)
            plan.conflicts shouldBe emptyList<TrackingChoice>()
            plan.snapshot shouldBe base
        }
    }

    @Test
    fun `explicit work removal survives retries without a remote payload`() {
        val original = work("shared", main)
        val removal = TrackingSnapshot(removed = listOf("shared"))
        val initial = TrackingMerge.merge(snapshot(original), removal, null)
        initial.conflicts shouldBe emptyList<TrackingChoice>()
        initial.snapshot shouldBe removal
        TrackingMerge.merge(initial.snapshot, snapshot(), null).snapshot shouldBe removal
    }

    @Test
    fun `unchanged remote work requires approval before propagating local absence`() {
        val original = withProgress(work("shared", main), main, 8.0)
        val base = snapshot(original)
        val local = snapshot()
        val remote = snapshot(original)
        val preview = TrackingMerge.merge(base, local, remote)
        val choice = preview.conflicts.single()
        preview.snapshot.works shouldBe listOf(original)
        preview.snapshot.removed shouldBe emptyList<String>()
        choice.local shouldBe "Stop tracking on both devices"
        choice.remote.contains("Chapter 8.0") shouldBe true

        val keep = TrackingMerge.merge(base, local, remote, mapOf(choice.id to Pick.REMOTE))
        keep.conflicts shouldBe emptyList<TrackingChoice>()
        keep.snapshot shouldBe remote

        val remove = TrackingMerge.merge(base, local, remote, mapOf(choice.id to Pick.LOCAL))
        remove.conflicts shouldBe emptyList<TrackingChoice>()
        remove.snapshot.works shouldBe emptyList<BackupLocalTrackedWork>()
        remove.snapshot.removed shouldBe listOf("shared")
    }

    @Test
    fun `remote tombstone ignores clock only updates`() {
        val original = withProgress(work("shared", main), main, 12.0)
        val local = original.copy(
            updatedAt = 999,
            lastProgressAt = 999,
            sourceProgress = original.sourceProgress.map { it.copy(progressAt = 999, updatedAt = 999) },
        )
        val plan = TrackingMerge.merge(snapshot(original), snapshot(local), TrackingSnapshot(removed = listOf("shared")))
        plan.conflicts shouldBe emptyList<TrackingChoice>()
        plan.snapshot.works shouldBe emptyList<BackupLocalTrackedWork>()
        plan.snapshot.removed shouldBe listOf("shared")
    }

    @Test
    fun `choosing the edited side of a work deletion preserves tracking and clears its marker`() {
        val original = work("shared", main)
        val local = snapshot(original.copy(status = "ON_HOLD"))
        val remote = TrackingSnapshot(removed = listOf("shared"))
        val preview = TrackingMerge.merge(snapshot(original), local, remote)
        val choice = preview.conflicts.single()
        choice.remote shouldBe "Do not track this manga"

        val keep = TrackingMerge.merge(snapshot(original), local, remote, mapOf(choice.id to Pick.LOCAL))
        keep.snapshot.works.single().status shouldBe "ON_HOLD"
        keep.snapshot.removed shouldBe emptyList<String>()

        val remove = TrackingMerge.merge(snapshot(original), local, remote, mapOf(choice.id to Pick.REMOTE))
        remove.snapshot.works shouldBe emptyList<BackupLocalTrackedWork>()
        remove.snapshot.removed shouldBe listOf("shared")
    }

    @Test
    fun `deletion and local aliases preserve the accepted ID marker`() {
        val original = work("shared", main)
        val localWithAlias = original.copy(id = "new-local")
        val plan = TrackingMerge.merge(snapshot(original), snapshot(localWithAlias), TrackingSnapshot(removed = listOf("shared")))
        plan.conflicts shouldBe emptyList<TrackingChoice>()
        plan.snapshot.removed shouldBe listOf("new-local", "shared")
    }

    @Test
    fun `old tombstoned rows cannot resurrect after a device returns offline`() {
        val shared = TrackingSnapshot(removed = listOf("shared"))
        val stale = snapshot(work("shared", main))
        val preview = TrackingMerge.merge(shared, snapshot(), stale)
        val choice = preview.conflicts.single()
        preview.snapshot.works shouldBe emptyList<BackupLocalTrackedWork>()
        val resolved = TrackingMerge.merge(shared, snapshot(), stale, mapOf(choice.id to Pick.LOCAL))
        resolved.conflicts shouldBe emptyList<TrackingChoice>()
        resolved.snapshot shouldBe shared
    }

    @Test
    fun `an accepted alias retirement points the old device at the live shared ID`() {
        val old = work("old", main)
        val new = old.copy(id = "shared")
        val plan = TrackingMerge.merge(snapshot(old), snapshot(old), TrackingSnapshot(works = listOf(new), removed = listOf("old")))
        plan.conflicts shouldBe emptyList<TrackingChoice>()
        plan.snapshot.works.single().id shouldBe "shared"
        plan.snapshot.removed shouldBe listOf("old")
    }

    @Test
    fun `independent list membership and confirmed group additions merge by key`() {
        val original = work("shared", main).copy(lists = listOf(list("Read next")))
        val local = original.copy(sources = listOf(main, alt), lists = emptyList())
        val remote = original.copy(sources = listOf(main, extra), lists = original.lists + list("Favorites"))
        val plan = TrackingMerge.merge(snapshot(original), snapshot(local), snapshot(remote))
        plan.conflicts shouldBe emptyList<TrackingChoice>()
        plan.snapshot.works.single().sources shouldBe listOf(main, alt, extra)
        plan.snapshot.works.single().lists.map { it.name } shouldBe listOf("Favorites")
    }

    @Test
    fun `an authoritative membership removal merges with an unrelated edit and keeps its exclusion`() {
        val original = withProgress(work("shared", main, alt), alt, 9.0)
        val local = work("shared", main)
        val remote = original.copy(status = "ON_HOLD")
        val exclusion = BackupLocalTrackingExclusion(alt.source, alt.url)
        val plan = TrackingMerge.merge(snapshot(original), TrackingSnapshot(works = listOf(local), exclusions = listOf(exclusion)), snapshot(remote))
        plan.conflicts shouldBe emptyList<TrackingChoice>()
        val saved = plan.snapshot.works.single()
        saved.sources shouldBe listOf(main)
        saved.status shouldBe "ON_HOLD"
        saved.sourceProgress shouldBe emptyList<BackupLocalTrackedWorkSourceProgress>()
        saved.hasLastChapterSource shouldBe false
        plan.snapshot.exclusions shouldBe listOf(exclusion)
    }

    @Test
    fun `member exclusion against an edited edition can choose edited progress or removal`() {
        val original = work("shared", main, alt)
        val local = TrackingSnapshot(works = listOf(work("shared", main)), exclusions = listOf(BackupLocalTrackingExclusion(alt.source, alt.url)))
        val remote = snapshot(withProgress(original, alt, 4.0))
        val preview = TrackingMerge.merge(snapshot(original), local, remote)
        val choice = preview.conflicts.single()
        val retained = TrackingMerge.merge(snapshot(original), local, remote, mapOf(choice.id to Pick.REMOTE))
        retained.conflicts shouldBe emptyList<TrackingChoice>()
        retained.snapshot.works.single().sourceProgress.single().chapterNumber shouldBe 4.0
        retained.snapshot.exclusions shouldBe emptyList<BackupLocalTrackingExclusion>()

        val excluded = TrackingMerge.merge(snapshot(original), local, remote, mapOf(choice.id to Pick.LOCAL))
        excluded.snapshot.works.single().sources shouldBe listOf(main)
        excluded.snapshot.works.single().hasLastChapterSource shouldBe false
        excluded.snapshot.exclusions shouldBe local.exclusions
    }

    @Test
    fun `either side can clear an exclusion on a still detached edition`() {
        val accepted = TrackingSnapshot(exclusions = listOf(BackupLocalTrackingExclusion(main.source, main.url)))
        val remoteClear = TrackingMerge.merge(accepted, accepted, snapshot())
        val localClear = TrackingMerge.merge(accepted, snapshot(), accepted)
        val remoteUnavailable = TrackingMerge.merge(accepted, accepted, null)
        remoteClear.conflicts shouldBe emptyList<TrackingChoice>()
        localClear.conflicts shouldBe emptyList<TrackingChoice>()
        remoteClear.snapshot.exclusions shouldBe emptyList<BackupLocalTrackingExclusion>()
        localClear.snapshot.exclusions shouldBe emptyList<BackupLocalTrackingExclusion>()
        remoteUnavailable.snapshot.exclusions shouldBe accepted.exclusions
    }

    @Test
    fun `clearing an exclusion while reattaching an edition still needs review`() {
        val accepted = TrackingSnapshot(exclusions = listOf(BackupLocalTrackingExclusion(main.source, main.url)))
        val stale = snapshot(work("stale", main))
        val plan = TrackingMerge.merge(accepted, accepted, stale)
        val choice = plan.conflicts.single()
        plan.snapshot.exclusions shouldBe accepted.exclusions
        plan.snapshot.works shouldBe emptyList<BackupLocalTrackedWork>()
        val keepTracking = TrackingMerge.merge(accepted, accepted, stale, mapOf(choice.id to Pick.REMOTE))
        keepTracking.snapshot.exclusions shouldBe emptyList<BackupLocalTrackingExclusion>()
        keepTracking.snapshot.works.single().sources shouldBe listOf(main)
    }

    @Test
    fun `overlapping split groups need a stable choice and preserve distinct ownership`() {
        val original = work("shared", main, alt)
        val local = snapshot(work("shared", main), work("split", alt))
        val remote = snapshot(original.copy(status = "ON_HOLD"))
        val plan = TrackingMerge.merge(snapshot(original), local, remote)
        val choice = plan.conflicts.single()
        val reordered = TrackingMerge.merge(snapshot(original), local.copy(works = local.works.reversed()), remote)
        reordered shouldBe plan
        val selected = TrackingMerge.merge(snapshot(original), local, remote, mapOf(choice.id to Pick.REMOTE))
        selected.snapshot.works.single().sources shouldBe listOf(main, alt)
        selected.snapshot.removed shouldBe listOf("split")
        selected.conflicts shouldBe emptyList<TrackingChoice>()
    }

    @Test
    fun `choosing a split retains other device edition edits and previews incompatible group details`() {
        val original = work("shared", main, alt)
        val local = snapshot(work("shared", main).copy(status = "DROPPED"), work("split", alt))
        val updatedAlt = alt.copy(inheritanceOptedOut = true)
        val remoteWork = withProgress(original.copy(status = "ON_HOLD", sources = listOf(main, updatedAlt)), alt, 7.0)
        val remote = snapshot(remoteWork)
        val base = snapshot(original)
        val choice = TrackingMerge.merge(base, local, remote).conflicts.single()
        choice.local.contains("Dropped") shouldBe true
        choice.remote.contains("On hold") shouldBe true
        choice.remote.contains("Chapter 7.0") shouldBe true
        choice.local.contains("will be lost") shouldBe true

        val result = TrackingMerge.merge(base, local, remote, mapOf(choice.id to Pick.LOCAL))
        result.conflicts shouldBe emptyList<TrackingChoice>()
        val split = result.snapshot.works.single { it.id == "split" }
        split.sources.single().inheritanceOptedOut shouldBe true
        split.sourceProgress.single().chapterNumber shouldBe 7.0
        split.lastChapterNumber shouldBe 7.0
        result.snapshot.works.single { it.id == "shared" }.status shouldBe "DROPPED"
    }

    @Test
    fun `choosing a merged group carries a verified edition reset without changing its status`() {
        val trackedAlt = withProgress(work("alt", alt), alt, 15.0)
        val base = snapshot(work("shared", main), trackedAlt)
        val local = snapshot(work("shared", main), work("alt", alt).copy(status = "DROPPED"))
        val merged = withProgress(work("shared", main, alt).copy(status = "ON_HOLD"), alt, 15.0)
        val remote = TrackingSnapshot(works = listOf(merged), removed = listOf("alt"))
        val choice = TrackingMerge.merge(base, local, remote).conflicts.single()
        val plan = TrackingMerge.merge(base, local, remote, mapOf(choice.id to Pick.REMOTE))
        plan.conflicts shouldBe emptyList<TrackingChoice>()
        val saved = plan.snapshot.works.single()
        saved.sources shouldBe listOf(main, alt)
        saved.status shouldBe "ON_HOLD"
        saved.hasLastChapterNumber shouldBe false
        saved.sourceProgress shouldBe emptyList<BackupLocalTrackedWorkSourceProgress>()
        plan.snapshot.removed shouldBe listOf("alt")
    }

    @Test
    fun `an earlier layout pick remains valid when divergent edition progress needs a follow up`() {
        val original = work("shared", main, alt)
        val base = snapshot(original)
        val local = snapshot(work("shared", main), withProgress(work("split", alt), alt, 9.0))
        val remote = snapshot(withProgress(original, alt, 5.0))
        val layout = TrackingMerge.merge(base, local, remote).conflicts.single()
        val layoutPick = mapOf(layout.id to Pick.LOCAL)
        val progress = TrackingMerge.merge(base, local, remote, layoutPick).conflicts.single()
        val resolved = TrackingMerge.merge(base, local, remote, layoutPick + (progress.id to Pick.REMOTE))
        resolved.conflicts shouldBe emptyList<TrackingChoice>()
        resolved.snapshot.works.single { it.id == "split" }.sourceProgress.single().chapterNumber shouldBe 5.0
    }

    @Test
    fun `duplicate identical records collapse but contradictory ownership cannot be applied`() {
        val original = work("shared", main)
        val duplicate = TrackingMerge.merge(null, snapshot(original, original), null)
        duplicate.snapshot.works shouldBe listOf(original)
        duplicate.conflicts shouldBe emptyList<TrackingChoice>()

        val invalid = snapshot(original, work("overlap", main))
        val clean = snapshot(original)
        val preview = TrackingMerge.merge(null, clean, invalid)
        val choice = preview.conflicts.single()
        val rejected = TrackingMerge.merge(null, clean, invalid, mapOf(choice.id to Pick.REMOTE))
        rejected.conflicts.size shouldBe 1
        rejected.conflicts.single().id shouldBe choice.id
        rejected.snapshot.works shouldBe listOf(original)
    }

    @Test
    fun `legacy omitted member collections do not clear baseline bindings or lists`() {
        val original = withProgress(work("shared", main), main, 8.0).copy(lists = listOf(list("Favorites")))
        val legacy = original.copy(
            status = "ON_HOLD",
            sources = emptyList(),
            sourceProgress = emptyList(),
            lists = emptyList(),
            hasSources = false,
            hasSourceProgress = false,
            hasLists = false,
        )
        val plan = TrackingMerge.merge(snapshot(original), snapshot(original), snapshot(legacy))
        val saved = plan.snapshot.works.single()
        plan.conflicts shouldBe emptyList<TrackingChoice>()
        saved.sources shouldBe original.sources
        saved.sourceProgress shouldBe original.sourceProgress
        saved.lists shouldBe original.lists
        saved.status shouldBe "ON_HOLD"
    }

    @Test
    fun `choosing remote content for an existing ID preserves local creation metadata`() {
        val local = snapshot(work("shared", main).copy(createdAt = 90, updatedAt = 100))
        val remote = snapshot(work("shared", main).copy(status = "COMPLETED"))
        val choice = TrackingMerge.merge(null, local, remote).conflicts.single()
        val resolved = TrackingMerge.merge(null, local, remote, mapOf(choice.id to Pick.REMOTE))
        val saved = resolved.snapshot.works.single()
        resolved.conflicts shouldBe emptyList<TrackingChoice>()
        saved.status shouldBe "COMPLETED"
        saved.createdAt shouldBe 90L
        saved.updatedAt shouldBe 90L
    }

    private fun snapshot(vararg works: BackupLocalTrackedWork) = TrackingSnapshot(works = works.toList())

    private fun work(id: String, vararg editions: BackupLocalTrackedWorkSource) = BackupLocalTrackedWork(
        id = id,
        title = "Manga",
        normalizedTitle = "manga",
        status = "READING",
        sources = editions.toList(),
        hasSources = true,
        hasSourceProgress = true,
        hasLists = true,
        scoreScaleVersion = 1,
        createdAt = 1,
        updatedAt = 1,
    )

    private fun edition(source: Long, url: String, title: String) = BackupLocalTrackedWorkSource(
        source = source,
        url = url,
        title = title,
        confidence = 100,
        confirmation = "USER_CONFIRMED",
        hasSource = true,
        createdAt = 1,
        updatedAt = 1,
    )

    private fun list(name: String) = BackupLocalTrackedWorkList(name = name, createdAt = 1)

    private fun withProgress(work: BackupLocalTrackedWork, edition: BackupLocalTrackedWorkSource, chapter: Double) = work.copy(
        lastChapterSource = edition.source,
        hasLastChapterSource = true,
        lastChapterNumber = chapter,
        hasLastChapterNumber = true,
        lastChapterUrl = "/chapter/$chapter",
        lastChapterLabel = "Chapter $chapter",
        lastProgressAt = 2,
        updatedAt = 2,
        sourceProgress = listOf(
            BackupLocalTrackedWorkSourceProgress(
                source = edition.source,
                url = edition.url,
                chapterNumber = chapter,
                hasChapterNumber = true,
                chapterUrl = "/chapter/$chapter",
                chapterLabel = "Chapter $chapter",
                progressAt = 2,
                updatedAt = 2,
                hasSource = true,
            ),
        ),
    )
}
