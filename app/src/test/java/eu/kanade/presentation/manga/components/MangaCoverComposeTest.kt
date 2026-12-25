package eu.kanade.presentation.manga.components

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException
import tachiyomi.domain.manga.model.MangaCover as MangaCoverModel

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30])
class MangaCoverComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var previousLoader: ImageLoader
    private lateinit var loader: ImageLoader

    @OptIn(coil3.annotation.DelicateCoilApi::class)
    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        previousLoader = SingletonImageLoader.get(context)
        loader = ImageLoader.Builder(context)
            .components {
                add(object : Fetcher.Factory<MangaCoverModel> {
                    override fun create(data: MangaCoverModel, options: Options, imageLoader: ImageLoader) = Fetcher {
                        if (data.url == BROKEN) throw IOException("no cover")
                        ImageFetchResult(Bitmap.createBitmap(20, 30, Bitmap.Config.ARGB_8888).asImage(), false, DataSource.MEMORY)
                    }
                })
            }
            .build()
        SingletonImageLoader.setUnsafe(loader)
    }

    @OptIn(coil3.annotation.DelicateCoilApi::class)
    @After
    fun tearDown() {
        SingletonImageLoader.setUnsafe(previousLoader)
        loader.shutdown()
    }

    private fun cover(id: Long, url: String) =
        MangaCoverModel(mangaId = id, sourceId = 1L, isMangaFavorite = false, ogUrl = url, lastModified = 0L)

    @Test
    fun loadedAndFailedCoversKeepTheirSizeDescriptionAndClick() {
        var data by mutableStateOf(cover(1L, "good"))
        val loaded = mutableListOf<Long>()
        var errors = 0
        var clicks = 0
        compose.setContent {
            MaterialTheme {
                MangaCover.Book(
                    data = data,
                    modifier = Modifier.width(100.dp),
                    contentDescription = "Cover",
                    onClick = { clicks++ },
                    onCoverLoaded = { cover, _ -> loaded += cover.mangaId },
                    onCoverError = { errors++ },
                )
            }
        }
        // The loader answers on the main thread, which only runs when the test idles
        fun waitFor(condition: () -> Boolean) = compose.waitUntil(5_000) { compose.runOnIdle(condition) }
        fun check() {
            compose.onAllNodesWithContentDescription("Cover").assertCountEquals(1)
            compose.onNodeWithContentDescription("Cover")
                .assertWidthIsEqualTo(100.dp)
                .assertHeightIsEqualTo(150.dp)
                .performClick()
        }
        waitFor { loaded == listOf(1L) }
        check()
        compose.runOnIdle { data = cover(2L, BROKEN) }
        waitFor { errors == 1 }
        check()
        compose.runOnIdle { data = cover(3L, "good again") }
        waitFor { loaded == listOf(1L, 3L) }
        check()
        compose.runOnIdle { assertEquals(3, clicks) }
    }

    private companion object {
        const val BROKEN = "broken"
    }
}
