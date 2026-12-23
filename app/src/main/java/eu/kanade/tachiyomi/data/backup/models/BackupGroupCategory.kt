package eu.kanade.tachiyomi.data.backup.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

// KMK: file backups contain effective assignments, never the device's undo journal.
@Serializable
data class BackupGroupCategory(
    @ProtoNumber(1) val name: String,
    @ProtoNumber(2) val groupIds: List<String> = emptyList(),
)
