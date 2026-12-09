package exh.recs

import eu.kanade.tachiyomi.extension.model.Extension
import exh.recs.discovery.NonInstalledSourceSuggestion
import exh.recs.discovery.NonInstalledSuggestionReason
import exh.recs.discovery.SourcesToTrySearchAndSort
import exh.recs.discovery.SourcesToTrySortMode
import tachiyomi.domain.taste.model.SourceEvaluationVerdict

// KMK -->

/**
 * The top of Suggested for you (Recommendation settings), shown again in the Extensions tab. Only extensions Find new
 * sources rated a Strong fit or Worth trying are listed here; suggestions from language or repository alone stay on
 * the full list.
 */
object SuggestedExtensions {
    const val MAX = 5

    /** A row of the Extensions tab chosen for Suggested for you, with its verdict and the suggestion behind it. */
    data class Pick(
        val row: Extension.Available,
        val verdict: SourceEvaluationVerdict,
        val suggestion: NonInstalledSourceSuggestion,
    )

    /**
     * Up to [MAX] of the Extensions tab's [available] rows, in the full list's Best fit order, each with its verdict.
     * An extension with several suggested sources appears once, at its best source's place.
     *
     * The tab lists one row per source, named `<package>-<source id>` (GetExtensionsByType), so a suggestion is matched
     * to the row for its own source rather than to its extension's package.
     */
    fun pick(
        available: List<Extension.Available>,
        suggestions: List<NonInstalledSourceSuggestion>,
    ): List<Pick> {
        if (available.isEmpty() || suggestions.isEmpty()) return emptyList()
        val rows = available.associateBy { it.pkgName to it.signatureHash }
        return inBestFitOrder(suggestions)
            .asSequence()
            .mapNotNull { suggestion ->
                val verdict = verdict(suggestion) ?: return@mapNotNull null
                val source = suggestion.source ?: return@mapNotNull null
                val extension = suggestion.extension
                val row = rows["${extension.pkgName}-${source.id}" to extension.signatureHash] ?: return@mapNotNull null
                (extension.pkgName to extension.signatureHash) to Pick(row, verdict, suggestion)
            }
            .distinctBy { (extensionKey) -> extensionKey }
            .map { (_, pick) -> pick }
            .take(MAX)
            .toList()
    }

    fun all(
        suggestions: List<NonInstalledSourceSuggestion>,
        query: String,
        sortMode: SourcesToTrySortMode,
    ): List<NonInstalledSourceSuggestion> {
        val matches = SourcesToTrySearchAndSort.search(suggestions, query)
        val packages = inBestFitOrder(matches).distinctBy { it.installPackageKey }
        return if (sortMode == SourcesToTrySortMode.BEST_FIT) packages else SourcesToTrySearchAndSort.sort(packages, sortMode)
    }

    private fun inBestFitOrder(suggestions: List<NonInstalledSourceSuggestion>): List<NonInstalledSourceSuggestion> {
        val (strong, worthTrying) = suggestions.filter(::isEligible)
            .partition { verdict(it) == SourceEvaluationVerdict.STRONG_FIT }
        return SourcesToTrySearchAndSort.sort(strong, SourcesToTrySortMode.BEST_FIT) +
            SourcesToTrySearchAndSort.sort(worthTrying, SourcesToTrySortMode.BEST_FIT)
    }

    internal fun isEligible(suggestion: NonInstalledSourceSuggestion): Boolean =
        suggestion.source != null && verdict(suggestion) != null

    private fun verdict(suggestion: NonInstalledSourceSuggestion): SourceEvaluationVerdict? = when {
        NonInstalledSuggestionReason.EvaluatedStrongFit in suggestion.reasons -> SourceEvaluationVerdict.STRONG_FIT
        NonInstalledSuggestionReason.EvaluatedWorthTrying in suggestion.reasons -> SourceEvaluationVerdict.WORTH_TRYING
        else -> null
    }
}

// KMK <--
