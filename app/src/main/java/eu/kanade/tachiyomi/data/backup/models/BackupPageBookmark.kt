package eu.kanade.tachiyomi.data.backup.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

/** KMK: a page the user bookmarked, in the chapter with this [url]. */
@Serializable
data class BackupPageBookmark(
    @ProtoNumber(1) val url: String,
    @ProtoNumber(2) val page: Int = 0,
)
