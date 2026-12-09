package exh.recs.bestversion

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.SourceRuntime
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import eu.kanade.tachiyomi.source.getOrThrowSourceRuntimeException
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import exh.util.DataSaver
import exh.util.DataSaver.Companion.getImage
import okio.FileSystem
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.IOException

/** The comparison uses the same source image request and data-saver settings as the reader. */
internal data class BestVersionReaderImage(
    val sourceId: Long,
    val index: Int,
    val pageUrl: String,
    val imageUrl: String,
) {
    class Factory : Fetcher.Factory<BestVersionReaderImage> {
        override fun create(data: BestVersionReaderImage, options: Options, imageLoader: ImageLoader): Fetcher = Fetcher {
            val source = Injekt.get<SourceManager>().get(data.sourceId) as? HttpSource
                ?: throw IOException("Source unavailable")
            val page = Page(data.index, data.pageUrl, data.imageUrl)
            val dataSaver = DataSaver(source, Injekt.get<SourcePreferences>())
            val response = SourceRuntime.run(source, SourceRuntimeOperation.Image) {
                (this as HttpSource).getImage(page, dataSaver)
            }.getOrThrowSourceRuntimeException()
            if (!response.isSuccessful) {
                response.close()
                throw IOException("Page image request failed")
            }
            val body = response.body
            SourceFetchResult(
                source = ImageSource(body.source(), FileSystem.SYSTEM),
                mimeType = body.contentType()?.toString(),
                dataSource = DataSource.NETWORK,
            )
        }
    }
}
