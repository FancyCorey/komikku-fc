package exh.recs.bestversion

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import okio.buffer
import okio.source
import java.io.IOException

/** Opens the image stream prepared by the reader's page loader. */
internal data class BestVersionReaderImage(val page: ReaderPage, val attempt: Int) {
    class Factory : Fetcher.Factory<BestVersionReaderImage> {
        override fun create(data: BestVersionReaderImage, options: Options, imageLoader: ImageLoader): Fetcher = Fetcher {
            val stream = data.page.stream?.invoke() ?: throw IOException("Reader page image unavailable")
            SourceFetchResult(
                source = ImageSource(stream.source().buffer(), options.fileSystem),
                mimeType = null,
                dataSource = DataSource.DISK,
            )
        }
    }
}
