package exh.recs

import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow

// KMK -->
/**
 * Rows kept ready off screen, so a scroll moves finished rows instead of building every cover on the way. Both sides are
 * equal because they swap when the reader turns around: a smaller side would drop rows just passed.
 */
internal val FeedCacheWindow = LazyLayoutCacheWindow(aheadFraction = 2f, behindFraction = 2f)

/** Cover grids hold many more covers per screen than the feed, so one screen on each side is enough. */
internal val CoverGridCacheWindow = LazyLayoutCacheWindow(aheadFraction = 1f, behindFraction = 1f)
// KMK <--
