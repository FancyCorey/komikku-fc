package exh.recs

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.repository.TasteRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * KMK 0.9.6 device check setup, disposable emulator only: puts Source A's edition of "Fixture shared manga 1" (the
 * For You "same titles on two sources" sample data) in the library and in a one-entry group, written the way a backup
 * restore writes groups. The check itself is done in the app's For You tab.
 */
class ForYouSharedTitleGroupSeed {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun guard() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("isolatedReader") == "true")
        assumeTrue(Build.HARDWARE.startsWith("ranchu"))
        assumeTrue(context.packageName == "app.komikku.dev")
        val name = android.provider.Settings.Global.getString(context.contentResolver, "device_name")
        assumeTrue(name == "KFC-Reader-Disposable")
    }

    @Test
    fun seedSourceAEditionInALibraryGroup() = runBlocking {
        val mangas = Injekt.get<MangaRepository>()
        val manga = mangas.getMangaByUrlAndSourceId(URL, SOURCE_A)
            ?: mangas.insertNetworkManga(
                listOf(Manga.create().copy(source = SOURCE_A, url = URL, ogTitle = TITLE, ogAuthor = "Fixture author", initialized = true)),
            ).single()
        mangas.update(MangaUpdate(id = manga.id, favorite = true, dateAdded = System.currentTimeMillis()))
        val now = System.currentTimeMillis()
        Injekt.get<TasteRepository>().restoreCrossSourceGroupState(
            linkUpserts = listOf(CrossSourceMangaLink(SOURCE_A, URL, GROUP, TITLE, now, now)),
            linkDeletes = emptyList(),
            primaryUpserts = listOf(CrossSourceGroupPrimary(GROUP, SOURCE_A, URL, now)),
            primaryDeletes = emptyList(),
        )
        assertEquals(true, mangas.getMangaById(manga.id).favorite)
    }

    private companion object {
        const val SOURCE_A = 910_000_000_000_000_101L
        const val URL = "/fixture/alpha/1"
        const val TITLE = "Fixture shared manga 1"
        const val GROUP = "kmk-fixture-shared-1"
    }
}
