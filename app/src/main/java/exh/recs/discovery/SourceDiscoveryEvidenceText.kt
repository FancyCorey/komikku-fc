package exh.recs.discovery

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import dev.icerock.moko.resources.StringResource
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource

@Composable
internal fun SourceDiscoveryEvidenceText(
    sampleCount: Int,
    taggedCount: Int?,
    newMatchCount: Int?,
    knownCount: Int?,
    label: StringResource,
) {
    if (sampleCount <= 0) return

    val matches = if (newMatchCount != null) {
        pluralStringResource(KMR.plurals.source_discovery_new_match_count, newMatchCount, newMatchCount, sampleCount)
    } else {
        stringResource(KMR.strings.source_discovery_sampled_count, sampleCount)
    }
    val known = knownCount?.let { stringResource(KMR.strings.source_discovery_known_count, it) }
    val unmeasured = if (newMatchCount == null) {
        stringResource(KMR.strings.source_discovery_matches_unmeasured)
    } else {
        null
    }
    val coverage = taggedCount?.let {
        pluralStringResource(KMR.plurals.source_evaluation_metadata_sample_count, sampleCount, it, sampleCount)
    }
    val details = listOfNotNull(matches, unmeasured, known, coverage).joinToString(" · ")
    Text(
        text = stringResource(label, details),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
