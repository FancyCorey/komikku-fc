package eu.kanade.tachiyomi.data.sync.optional

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.eygraber.sqldelight.androidx.driver.AndroidxSqliteConfiguration
import com.eygraber.sqldelight.androidx.driver.AndroidxSqliteDatabaseType
import com.eygraber.sqldelight.androidx.driver.AndroidxSqliteDriver
import com.eygraber.sqldelight.androidx.driver.DefaultAndroidxSqliteConnectionFactory
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWork
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkSource
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.sync.SyncBackupPolicy
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.Test
import org.junit.runner.RunWith
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.core.common.preference.InMemoryPreferenceStore.InMemoryPreference
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.Chapters
import tachiyomi.data.Database
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.History
import tachiyomi.data.Mangas
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.UpdateStrategyColumnAdapter
import java.util.UUID

// A fresh test database and in-memory preferences. No app repositories, cloud clients or real accounts.
@OptIn(ExperimentalSerializationApi::class)
@RunWith(AndroidJUnit4::class)
class OptionalSyncDeviceTest {
    @Test
    fun firstReviewRetryOfflineRemovalAndSavedPageRoundTrip() = runBlocking {
        openDevice { exercise(it) }
    }

    private suspend fun openDevice(block: suspend (AndroidDatabaseHandler) -> Unit) {
        val driver = AndroidxSqliteDriver(
            connectionFactory = DefaultAndroidxSqliteConnectionFactory(BundledSQLiteDriver()),
            databaseType = AndroidxSqliteDatabaseType.Memory,
            schema = Database.Schema,
            configuration = AndroidxSqliteConfiguration(isForeignKeyConstraintsEnabled = true),
        )
        val db = Database(
            driver = driver,
            historyAdapter = History.Adapter(last_readAdapter = DateColumnAdapter),
            mangasAdapter = Mangas.Adapter(
                genreAdapter = StringListColumnAdapter,
                update_strategyAdapter = UpdateStrategyColumnAdapter,
                memoAdapter = MemoColumnAdapter,
            ),
            chaptersAdapter = Chapters.Adapter(memoAdapter = MemoColumnAdapter),
        )
        try {
            block(AndroidDatabaseHandler(db, driver))
        } finally {
            driver.close()
        }
    }

    private fun samplePreferences(): SyncPreferences {
        val prefs = SyncPreferences(
            InMemoryPreferenceStore(
                sequenceOf(
                    InMemoryPreference(SyncPreferences.TRACKED_MANGA_SYNC_KEY, true, false),
                    InMemoryPreference(SyncPreferences.SAVED_PAGES_SYNC_KEY, true, false),
                ),
            ),
        )
        prefs.syncService.set(2)
        prefs.googleDriveAccount.set("sample.invalid")
        return prefs
    }

    private fun sampleWork(): BackupLocalTrackedWork {
        val source = BackupLocalTrackedWorkSource(
            source = 1,
            url = "/demo",
            title = "Demo",
            confidence = 100,
            confirmation = "USER_CONFIRMED",
            createdAt = 1,
            updatedAt = 10,
            hasSource = true,
        )
        return BackupLocalTrackedWork(
            id = "sample",
            title = "Demo",
            normalizedTitle = "demo",
            status = "READING",
            createdAt = 1,
            updatedAt = 10,
            sources = listOf(source),
            scoreScaleVersion = 1,
            hasSources = true,
            hasLists = true,
            hasSourceProgress = true,
        )
    }

    private suspend fun exercise(handler: AndroidDatabaseHandler) {
        val prefs = samplePreferences()
        val opts = prefs.getSyncSettings()
        check(opts.savedPages && opts.trackedManga)
        val store = SyncStore.active(prefs, handler)
        val first = TrackingSnapshot(works = listOf(sampleWork()))
        val wire = TrackingWire(UUID.randomUUID().toString(), first, 1)
        val pick = SavedPick(1, "/demo", "Demo", "Example", "source")
        val page = SavedPage(UUID.randomUUID().toString(), 100, listOf(pick))
        val shelf = SavedShelf(listOf(page), version = 1)
        val empty = Backup(emptyList())
        val remote = empty.copy(syncedTracking = Json.encodeToString(wire), savedForYou = shelf.encode())
        val sync = OptionalSync(handler, prefs, opts)
        val newer = remote.copy(savedForYou = """{"version":2}""")
        check(sync.prepare(empty, newer) == newer && sync.savedFull && sync.reviewRequired)
        check(sync.prepare(empty, remote) == remote && sync.reviewRequired)
        sync.finish()
        check(TrackingGraph.capture(handler).works.isEmpty() && store.read("base") == null)
        check(SavedShelf.decode(store.read("pages")) == shelf)
        val preview = Json.decodeFromString<ReviewRecord>(checkNotNull(store.read("review")))
        check(preview.review.first && preview.review.remoteCount == 1)
        SyncReview.approve(preview.review.token, emptyMap(), prefs, handler)
        val sent = sync.prepare(empty, remote)
        check(!sync.reviewRequired && store.read("base") == null)
        check(sync.prepare(empty, remote) == sent)
        sync.finish()
        check(TrackingGraph.capture(handler).works.single().id == "sample")
        check(store.read("review") == null && store.read("base") == sent.syncedTracking)
        val deleted = remote.copy(
            syncedTracking = Json.encodeToString(
                wire.copy(
                    snapshot = TrackingSnapshot(removed = listOf("sample")),
                    ancestors = listOf(checkNotNull(sent.syncedTracking).revision()),
                ),
            ),
            savedForYou = SavedShelf(removed = listOf(page.id), version = 1).encode(),
        )
        sync.prepare(empty, deleted)
        prefs.googleDriveAccount.set("other.invalid")
        check(runCatching { sync.finish() }.isFailure)
        check(TrackingGraph.capture(handler).works.size == 1)
        prefs.googleDriveAccount.set("sample.invalid")
        sync.prepare(empty, deleted)
        sync.finish()
        check(TrackingGraph.capture(handler).works.isEmpty())
        check(SavedShelf.decode(store.read("pages")).pages.isEmpty())
        val long = "a".repeat(99_999) + "\uD83D\uDCD6" + "b".repeat(150_000)
        handler.await(inTransaction = true) {
            store.writeTo(this, "check", long)
            check(app_state_valueQueries.getAll().executeAsList().isEmpty())
        }
        check(store.read("check") == long)
    }

    @Test
    fun twoDevicesReconcileLongOfflineChangesAndRemovals() = runBlocking {
        openDevice { phone ->
            openDevice { tablet ->
                val cloud = Cloud()
                val a = Peer(phone)
                val b = Peer(tablet)
                val first = sampleWork()
                a.edit { first }
                val page = a.save("First")
                a.send(cloud)
                check(cloud.read()?.syncedTracking == null) // no first upload before approval
                a.approve()
                a.send(cloud)
                b.send(cloud)
                check(b.work() == null && b.pages() == listOf(page))
                b.approve()
                b.send(cloud)
                check(b.work()?.id == first.id)
                val rollback = cloud.read()

                // The tablet goes offline for 120 days. Its later clock must not revive
                // the removed page or overwrite the phone's independent status change.
                a.edit { first.copy(status = "COMPLETED", updatedAt = DAY * 10) }
                a.retire(page)
                a.send(cloud)
                val second = a.save("Second")
                a.send(cloud)
                b.edit { first.copy(score = 88.0, hasScore = true, updatedAt = DAY * 120) }
                val third = b.save("Third")
                b.send(cloud)
                a.send(cloud)
                for (peer in listOf(a, b)) {
                    val work = checkNotNull(peer.work())
                    check(work.status == "COMPLETED" && work.score == 88.0)
                    check(peer.pages().toSet() == setOf(second, third))
                }
                // Rejected conditional upload followed by a retry on a different revision.
                val stale = cloud.version
                val before = a.store.read("base")
                a.edit { it!!.copy(status = "READING", updatedAt = DAY * 121) }
                val attempt = a.prepare(cloud)
                b.edit { it!!.copy(status = "DROPPED", updatedAt = DAY * 122) }
                b.send(cloud)
                check(!cloud.put(stale, attempt) && a.store.read("base") == before)
                a.send(cloud)
                check(a.work()?.status == "READING")
                check(a.review().review.conflicts.isNotEmpty())
                a.approve(Pick.REMOTE)
                a.send(cloud)
                check(a.work()?.status == "DROPPED")
                // A restored old file is not an intentional reset.
                check(cloud.put(cloud.version, checkNotNull(rollback)))
                a.send(cloud)
                check(a.review().review.first && a.work()?.status == "DROPPED")
                check(page !in a.pages())
            }
        }
    }

    @Test
    fun editWhileUploadIsInFlightSurvivesLostReplyAndRetry() = runBlocking {
        openDevice { one ->
            openDevice { two ->
                val a = Peer(one)
                val b = Peer(two)
                val cloud = Cloud()
                a.edit { sampleWork() }
                for (peer in listOf(a, b)) {
                    peer.send(cloud)
                    peer.approve()
                    peer.send(cloud)
                }
                val base = checkNotNull(a.store.read("base"))
                val original = checkNotNull(a.work())
                b.edit { original.copy(status = "COMPLETED", updatedAt = DAY) }
                b.send(cloud)
                val download = a.prepare(cloud)
                // The user edits the same manga after the sync snapshot. The server accepts
                // the transfer, but the response arrives after the local change.
                a.edit { original.copy(score = 85.0, hasScore = true, updatedAt = DAY * 2) }
                val saved = a.save("While waiting")
                check(cloud.put(cloud.version, download))
                val stale = runCatching { a.finish() }.exceptionOrNull()
                check(stale is IllegalStateException && stale.message == "Local tracking changed after preview")
                check(a.store.read("base") == base && a.work()?.score == 85.0)
                // Drop the next reply entirely, then reconnect from both sides.
                check(cloud.put(cloud.version, a.prepare(cloud)))
                check(a.store.read("base") == base)
                b.send(cloud)
                a.send(cloud)
                b.send(cloud)
                for (peer in listOf(a, b)) {
                    val work = checkNotNull(peer.work())
                    check(work.status == "COMPLETED" && work.score == 85.0)
                    check(peer.pages() == listOf(saved))
                }
            }
        }
    }

    @Test
    fun stoppingTrackingNeedsApprovalAndSurvivesReconnection() = runBlocking {
        openDevice { one ->
            openDevice { two ->
                val a = Peer(one)
                val b = Peer(two)
                val cloud = Cloud()
                a.edit { sampleWork() }
                for (peer in listOf(a, b)) {
                    peer.send(cloud)
                    peer.approve()
                    peer.send(cloud)
                }
                a.edit { null }
                a.send(cloud)
                check(a.review().review.conflicts.isNotEmpty())
                check(b.work() != null)
                a.approve(Pick.LOCAL)
                a.send(cloud)
                b.send(cloud)
                check(b.work() == null)
                a.send(cloud)
                b.send(cloud)
                check(a.work() == null && b.work() == null)
            }
        }
    }

    // Only serialized backup bytes cross the device boundary.
    private class Cloud {
        var version = 0
        private var bytes: ByteArray? = null

        fun read() = bytes?.let { SyncBackupPolicy.decodeRemote(ProtoBuf, it) }

        fun put(expected: Int, value: Backup): Boolean {
            if (expected != version) return false
            bytes = ProtoBuf.encodeToByteArray(Backup.serializer(), value).also { check(it.isNotEmpty()) }
            version++
            return true
        }
    }

    private inner class Peer(val db: AndroidDatabaseHandler) {
        val prefs = samplePreferences()
        val store = SyncStore.active(prefs, db)
        private val sync = OptionalSync(db, prefs, prefs.getSyncSettings())

        suspend fun work() = TrackingGraph.capture(db).works.singleOrNull()

        suspend fun edit(change: (BackupLocalTrackedWork?) -> BackupLocalTrackedWork?) {
            val local = TrackingGraph.capture(db)
            val new = change(local.works.singleOrNull())
            val updated = TrackingSnapshot(works = listOfNotNull(new), removed = if (new == null) local.works.map { it.id } else emptyList())
            TrackingGraph.apply(db, local, updated) {}
        }

        suspend fun pages() = SavedShelf.decode(store.read("pages")).pages

        suspend fun save(title: String): SavedPage {
            val id = UUID.randomUUID().toString()
            val pick = SavedPick(1, "/title/$id", title, "Example", "source")
            val page = SavedPage(id, DAY, listOf(pick))
            add(SavedShelf(listOf(page), version = 1))
            return page
        }

        suspend fun retire(page: SavedPage) = add(SavedShelf(removed = listOf(page.id), version = 1))

        private suspend fun add(change: SavedShelf) = db.await(inTransaction = true) {
            val shelf = SavedShelf.decode(store.readFrom(this, "pages"))
            store.writeTo(this, "pages", shelf.merge(change).encode())
        }

        suspend fun review() = Json.decodeFromString<ReviewRecord>(checkNotNull(store.read("review")))

        suspend fun approve(pick: Pick = Pick.LOCAL) {
            val preview = review().review
            SyncReview.approve(preview.token, preview.conflicts.associate { it.id to pick }, prefs, db)
        }

        suspend fun prepare(cloud: Cloud): Backup {
            // The ordinary library is still present while first-time tracking awaits approval.
            val ordinary = Backup(listOf(BackupManga(source = 1L, url = "/example", title = "Example")))
            return sync.prepare(ordinary, cloud.read())
        }

        suspend fun finish() = sync.finish()

        suspend fun send(cloud: Cloud) {
            val version = cloud.version
            val upload = prepare(cloud)
            check(!sync.savedFull && !sync.trackingDeferred)
            check(cloud.put(version, upload))
            sync.finish()
        }
    }

    private companion object {
        const val DAY = 86_400_000L
    }
}
