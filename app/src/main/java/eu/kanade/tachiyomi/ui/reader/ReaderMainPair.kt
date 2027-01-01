package eu.kanade.tachiyomi.ui.reader

import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderSession
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.model.AlternateSourceBridgeKey
import tachiyomi.domain.taste.model.AlternateSourceBridgePolicy
import tachiyomi.domain.taste.model.CrossSourceRecordKey

// KMK: comparison needs two edition identities, never a fabricated gap, mapping or return chapter.
internal data class ReaderMainPair private constructor(
    val originId: Long,
    val targetId: Long,
    val bridgeKey: AlternateSourceBridgeKey,
    val generation: Long,
    val alternate: AlternateSourceReaderSession?,
) {
    companion object {
        fun fromAlternate(session: AlternateSourceReaderSession, generation: Long) = ReaderMainPair(
            session.primaryResumeRoute.mangaId,
            session.currentRoute.mangaId,
            session.bridgeKey,
            generation,
            session,
        )

        fun fromComparison(origin: Manga?, target: Manga, generation: Long, preview: Boolean): ReaderMainPair? {
            if (preview || origin == null || origin.id <= 0 || target.id <= 0 || origin.id == target.id) return null
            val key = AlternateSourceBridgeKey(
                CrossSourceRecordKey(origin.source, origin.url),
                CrossSourceRecordKey(target.source, target.url),
            )
            if (!AlternateSourceBridgePolicy.isValidKey(key)) return null
            return ReaderMainPair(origin.id, target.id, key, generation, null)
        }
    }
}
