package exh.recs.discovery

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.extension.ExtensionManager
import exh.recs.RecommendationSourceFilter
import exh.recs.evaluation.SourceAutoRecheckPolicy
import exh.recs.evaluation.SourceEvaluationDisplayPolicy
import exh.recs.evaluation.SourceRecommendationFitEligibility
import exh.recs.sourceprefs.RecommendationSourcePreferenceStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.taste.interactor.GetSourceEvaluations
import tachiyomi.domain.taste.interactor.GetSourceRecommendationFit
import tachiyomi.domain.taste.model.SourceEvaluationVerdict
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK -->
class GetNonInstalledSourceSuggestions(
    private val extensionManager: ExtensionManager = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val getSourceEvaluations: GetSourceEvaluations = Injekt.get(),
    private val getSourceRecommendationFit: GetSourceRecommendationFit = Injekt.get(),
    private val isDebugBuild: Boolean = BuildConfig.DEBUG,
    private val fixtureSignerSha256: String = BuildConfig.SOURCES_TO_TRY_FIXTURE_SIGNER_SHA256,
) {
    fun subscribe(): Flow<List<NonInstalledSourceSuggestion>> {
        val dismissedPref = sourcePreferences.dismissedNonInstalledRecommendationSources()
        val likedPref = sourcePreferences.likedRecommendationSourceKeys()
        // KMK: a stronger Like; paired with likedPref below to stay within combine's five flows
        val lovedPref = sourcePreferences.lovedRecommendationSourceKeys()
        val dislikedPref = sourcePreferences.dislikedRecommendationSourceKeys()
        // KMK v0.8.1-fix4: separate source/library-quality dislike axis
        val qualityDislikedPref = sourcePreferences.dislikedSourceQualityKeys()

        val extensionTripleFlow = combine(
            extensionManager.availableExtensionsFlow,
            extensionManager.installedExtensionsFlow,
            extensionManager.untrustedExtensionsFlow,
        ) { a, b, c -> Triple(a, b, c) }

        // kotlinx.coroutines combine supports max 5 type-safe direct params; pair the 6th flow
        // (evaluation records) with dislikedPref so we stay within the 5-source limit.
        // KMK --> v0.6.9: catch DB errors (e.g. missing source_evaluation table on older installs)
        // so Settings/Sources To Try render without crashing when the evaluation table is absent.
        val safeEvaluationsFlow = getSourceEvaluations.subscribeAll()
            .catch {
                logcat(LogPriority.ERROR) { "source_evaluation table unavailable; falling back to empty evaluations" }
                emit(emptyList())
            }
        // KMK <--
        val dislikedAndEvaluationsFlow = combine(
            dislikedPref.changes(),
            safeEvaluationsFlow,
            qualityDislikedPref.changes(),
        ) { dislikedRaw, evaluationList, qualityDislikedRaw ->
            Triple(dislikedRaw, evaluationList, qualityDislikedRaw)
        }

        return combine(
            extensionTripleFlow,
            dismissedPref.changes(),
            sourcePreferences.recommendationSourceLanguages().changes(),
            combine(likedPref.changes(), lovedPref.changes()) { liked, loved -> liked to loved },
            dislikedAndEvaluationsFlow,
        ) { (available, installed, untrusted), dismissedRaw, _, (likedRaw, lovedRaw), (dislikedRaw, evaluations, qualityDislikedRaw) ->
            val fits = try {
                getSourceRecommendationFit.awaitAll()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR) { "source recommendation-fit table unavailable; falling back to catalogue evidence" }
                emptyList()
            }
            val evidenceNow = System.currentTimeMillis()
            val nsfwEnabled = sourcePreferences.showNsfwSource.get()
            val blockExplicit = sourcePreferences.blockExplicitPornHentaiSources().get()
            val versionsByKey = available.flatMap { ext ->
                val ids: List<Long?> = if (ext.sources.isEmpty()) listOf(null) else ext.sources.map { it.id }
                ids.map { buildDismissalKey(ext.signatureHash, ext.pkgName, it) to ext.versionCode }
            }.groupBy({ it.first }, { it.second }).mapValues { (_, versions) -> versions.distinct().singleOrNull() }
            val applicableEvaluations = evaluations.filter { row ->
                val key = buildDismissalKey(row.signatureHash, row.extensionPkgName, row.sourceId)
                val availableVersion = versionsByKey[key]
                val isOfferedVersion = row.extensionVersionCode != null && row.extensionVersionCode == availableVersion
                val hasLegacySafetyVerdict = row.extensionVersionCode == null && (
                    row.verdict == SourceEvaluationVerdict.REJECTED ||
                        (blockExplicit && row.verdict == SourceEvaluationVerdict.EXPLICIT_HEAVY)
                    )
                key == row.evaluationKey && key in versionsByKey &&
                    !SourceEvaluationDisplayPolicy.isStaleForRanking(row, evidenceNow) &&
                    (isOfferedVersion || hasLegacySafetyVerdict)
            }
            val (versioned, legacySafety) = applicableEvaluations.partition { it.extensionVersionCode != null }
            val currentEvaluations = SourceEvidenceSelectionPolicy.latestEvaluations(legacySafety) +
                SourceEvidenceSelectionPolicy.latestEvaluations(versioned)
            val currentFits = SourceEvidenceSelectionPolicy.latestFits(
                fits.filter { row ->
                    val key = buildDismissalKey(row.signatureHash, row.extensionPkgName, row.sourceId)
                    val version = versionsByKey[key]
                    key == row.evaluationKey && version != null &&
                        version == SourceAutoRecheckPolicy.testedExtensionVersion(row) &&
                        SourceRecommendationFitEligibility.isFitCurrent(row, evidenceNow)
                },
            )
            val recLanguages = RecommendationSourceFilter.normalizeLanguages(
                sourcePreferences.recommendationSourceLanguages().get(),
            )
            val dismissed = NonInstalledSourceSuggestionStore.parse(dismissedRaw)
            val likedKeys = RecommendationSourcePreferenceStore.parse(likedRaw)
            val lovedKeys = RecommendationSourcePreferenceStore.parse(lovedRaw)
            val dislikedKeys = RecommendationSourcePreferenceStore.parse(dislikedRaw)
            val qualityDislikedKeys = RecommendationSourcePreferenceStore.parse(qualityDislikedRaw) // KMK v0.8.1-fix4
            val installedHints = installed.map { ext ->
                InstalledExtensionHints(
                    signatureHash = ext.signatureHash,
                    pkgName = ext.pkgName,
                    repoName = ext.storeName,
                    sourceNames = ext.sources.map { it.name },
                )
            }
            val scored = NonInstalledSourceSuggestionScorer.scoreAndFilter(
                available = available,
                installedHints = installedHints,
                untrusted = untrusted,
                recLanguages = recLanguages,
                nsfwEnabled = nsfwEnabled,
                // KMK -->
                blockExplicit = blockExplicit,
                // KMK <--
                dismissed = dismissed,
                // KMK: a loved source is kept like a liked one; its place at the top comes from withReactions below
                likedKeys = likedKeys + lovedKeys,
                dislikedKeys = dislikedKeys,
                // KMK -->
                evaluations = currentEvaluations,
                fits = currentFits,
                // KMK <--
                qualityDislikedKeys = qualityDislikedKeys, // KMK v0.8.1-fix4
            )
            val reacted = withReactions(scored, evaluations, lovedKeys = lovedKeys, likedKeys = likedKeys, dislikedKeys = dislikedKeys)
            SourcesToTryDebugFixture.appendSuggestions(
                mode = SourcesToTryDebugFixtureMode.fromPrefValue(
                    sourcePreferences.sourcesToTryFixtureMode().get(),
                ),
                isDebugBuild = isDebugBuild,
                expectedSignerSha256 = fixtureSignerSha256,
                available = available,
                installedPackages = installedHints.map { it.pkgName }.toSet(),
                untrustedPackages = untrusted.map { it.pkgName }.toSet(),
                enabledLanguages = recLanguages,
                showNsfw = nsfwEnabled,
                blockExplicit = blockExplicit,
                dismissed = dismissed,
                dislikedKeys = dislikedKeys,
                qualityDislikedKeys = qualityDislikedKeys,
                // The debug fixture only needs verdict filtering; keep its narrow contract while
                // the production scorer receives the full persisted evaluation record above.
                evaluations = currentEvaluations.mapValues { it.value.verdict },
                existing = reacted,
            )
        }
    }

    // KMK -->
    /** Marks loved suggestions and how much each catalogue resembles the sources the reader reacted to. */
    private fun withReactions(
        suggestions: List<NonInstalledSourceSuggestion>,
        evaluations: List<tachiyomi.domain.taste.model.SourceEvaluation>,
        lovedKeys: Set<String>,
        likedKeys: Set<String>,
        dislikedKeys: Set<String>,
    ): List<NonInstalledSourceSuggestion> {
        if (lovedKeys.isEmpty() && likedKeys.isEmpty() && dislikedKeys.isEmpty()) return suggestions
        val tagsBySource = evaluations
            .filter { it.sourceId != null }
            .groupBy { it.sourceId!! }
            .mapValues { (_, rows) -> SourceReactionAffinity.tags(rows.maxBy { it.evaluatedAt }.sampledTagsJson) }
            .filterValues { it.isNotEmpty() }
        fun sourceIds(keys: Set<String>) = keys.mapNotNull { it.substringAfterLast('|').toLongOrNull() }.toSet()
        val loved = sourceIds(lovedKeys)
        val liked = sourceIds(likedKeys)
        val disliked = sourceIds(dislikedKeys)
        return suggestions.map { suggestion ->
            val id = suggestion.source?.id
            fun tagsOf(ids: Set<Long>) = (ids - setOfNotNull(id)).mapNotNull(tagsBySource::get)
            val key = RecommendationSourcePreferenceStore.availableKey(
                suggestion.extension.signatureHash,
                suggestion.extension.pkgName,
                id,
            )
            suggestion.copy(
                loved = key in lovedKeys,
                affinity = SourceReactionAffinity.affinity(
                    candidate = id?.let(tagsBySource::get).orEmpty(),
                    loved = tagsOf(loved),
                    liked = tagsOf(liked),
                    disliked = tagsOf(disliked),
                ),
            )
        }
    }
    // KMK <--
}
// KMK <--
