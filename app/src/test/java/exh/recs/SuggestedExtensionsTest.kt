package exh.recs

import eu.kanade.tachiyomi.extension.model.Extension
import exh.recs.discovery.NonInstalledSourceSuggestion
import exh.recs.discovery.NonInstalledSuggestionReason
import exh.recs.discovery.SourcesToTryRankingEvidence
import exh.recs.discovery.SourcesToTrySortMode
import exh.recs.discovery.SuggestionConfidence
import mihon.domain.extension.model.ExtensionStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.taste.model.SourceEvaluationVerdict

// KMK -->
class SuggestedExtensionsTest {

    private fun ext(pkgName: String, signatureHash: String = "sig") = Extension.Available(
        name = pkgName,
        pkgName = pkgName,
        versionName = "1.0",
        versionCode = 1L,
        libVersion = 1.4,
        lang = "en",
        isNsfw = false,
        signatureHash = signatureHash,
        storeName = "Repo",
        sources = listOf(Extension.Available.Source(id = pkgName.hashCode().toLong(), lang = "en", name = pkgName, baseUrl = "")),
        apkUrl = "",
        iconUrl = "",
        store = ExtensionStore(
            indexUrl = "",
            name = "Repo",
            badgeLabel = "Repo",
            signingKey = signatureHash,
            contact = ExtensionStore.Contact(website = "", discord = null),
            isLegacy = false,
            extensionListUrl = null,
        ),
    )

    /** The Extensions tab's row for [extension]'s source, shaped the way GetExtensionsByType builds it. */
    private fun row(extension: Extension.Available, source: Extension.Available.Source = extension.sources.first()) =
        extension.copy(
            name = source.name,
            lang = source.lang,
            pkgName = "${extension.pkgName}-${source.id}",
            sources = listOf(source),
        )

    private fun pickPairs(
        available: List<Extension.Available>,
        suggestions: List<NonInstalledSourceSuggestion>,
    ) = SuggestedExtensions.pick(available, suggestions).map { it.row to it.verdict }

    private fun suggestion(
        extension: Extension.Available,
        score: Double,
        vararg reasons: NonInstalledSuggestionReason,
    ) = NonInstalledSourceSuggestion(
        extension = extension,
        source = extension.sources.first(),
        score = score,
        confidence = SuggestionConfidence.MEDIUM,
        reasons = reasons.toList(),
    )

    @Test
    fun `only checked strong fits and worth trying are suggested, strong fits first`() {
        val strong = ext("strong")
        val worth = ext("worth")
        val betterStrong = ext("better-strong")
        val languageOnly = ext("language")
        val worthTrying = suggestion(worth, 0.9, NonInstalledSuggestionReason.EvaluatedWorthTrying).copy(
            loved = true,
            affinity = 1.0,
            rankingEvidence = SourcesToTryRankingEvidence(
                recommendationQualityScore = 1.0,
                compatibilityNewMatchCount = 20,
            ),
        )
        val strongMatch = suggestion(strong, 0.5, NonInstalledSuggestionReason.EvaluatedStrongFit)
        val betterStrongMatch = suggestion(betterStrong, 0.6, NonInstalledSuggestionReason.EvaluatedStrongFit)
        val suggestions = listOf(
            worthTrying,
            suggestion(languageOnly, 0.99, NonInstalledSuggestionReason.LanguageMatch("en")),
            strongMatch,
            betterStrongMatch,
        )
        val available = listOf(row(worth), row(strong), row(languageOnly), row(betterStrong))
        assertEquals(
            listOf(
                row(betterStrong) to SourceEvaluationVerdict.STRONG_FIT,
                row(strong) to SourceEvaluationVerdict.STRONG_FIT,
                row(worth) to SourceEvaluationVerdict.WORTH_TRYING,
            ),
            pickPairs(available, suggestions),
        )
        assertEquals(
            listOf(betterStrongMatch, strongMatch, worthTrying),
            SuggestedExtensions.all(suggestions, "", SourcesToTrySortMode.BEST_FIT),
        )
    }

    @Test
    fun `an extension appears once and at most five are shown`() {
        val exts = (1..8).map { ext("ext$it") }
        val suggestions = exts.flatMap { e ->
            listOf(
                suggestion(e, 0.8, NonInstalledSuggestionReason.EvaluatedStrongFit),
                suggestion(e, 0.7, NonInstalledSuggestionReason.EvaluatedWorthTrying),
            )
        }
        val picked = pickPairs(exts.map { row(it) }, suggestions)
        assertEquals(SuggestedExtensions.MAX, picked.size)
        assertEquals(picked.map { it.first.pkgName }.distinct(), picked.map { it.first.pkgName })
    }

    @Test
    fun `a suggestion is shown only while its extension is still available with the same signer`() {
        val listed = ext("listed", signatureHash = "a")
        val otherSigner = ext("listed", signatureHash = "b")
        val picked = pickPairs(
            available = listOf(row(listed)),
            suggestions = listOf(
                suggestion(otherSigner, 0.9, NonInstalledSuggestionReason.EvaluatedStrongFit),
                suggestion(ext("installed-since"), 0.9, NonInstalledSuggestionReason.EvaluatedStrongFit),
            ),
        )
        assertEquals(emptyList<Pair<Extension.Available, SourceEvaluationVerdict>>(), picked)
    }

    @Test
    fun `a suggestion finds its source's row even though the tab renames rows per source`() {
        val english = Extension.Available.Source(id = 11L, lang = "en", name = "Multi EN", baseUrl = "")
        val spanish = Extension.Available.Source(id = 12L, lang = "es", name = "Multi ES", baseUrl = "")
        val multi = ext("multi").copy(lang = "all", sources = listOf(english, spanish))
        val picked = pickPairs(
            available = listOf(row(multi, english), row(multi, spanish)),
            suggestions = listOf(
                suggestion(multi, 0.9, NonInstalledSuggestionReason.EvaluatedStrongFit).copy(source = english),
                suggestion(multi, 0.8, NonInstalledSuggestionReason.EvaluatedWorthTrying).copy(source = spanish),
            ),
        )
        assertEquals(listOf(row(multi, english) to SourceEvaluationVerdict.STRONG_FIT), picked)
    }

    @Test
    fun `see all keeps the best matching source per signed extension`() {
        val en = Extension.Available.Source(id = 11L, lang = "en", name = "Shared name", baseUrl = "")
        val es = en.copy(id = 12L, lang = "es")
        val multi = ext("multi").copy(sources = listOf(en, es))
        val strong = suggestion(multi, 0.9, NonInstalledSuggestionReason.EvaluatedStrongFit)
        val worth = suggestion(multi, 0.8, NonInstalledSuggestionReason.EvaluatedWorthTrying).copy(source = es, loved = true)
        val otherSigner = suggestion(multi.copy(signatureHash = "other"), 0.7, NonInstalledSuggestionReason.EvaluatedWorthTrying)
        val languageOnly = suggestion(ext("only-language"), 1.0, NonInstalledSuggestionReason.LanguageMatch("en"))
        val suggestions = listOf(worth, languageOnly, otherSigner, strong)

        assertEquals(listOf(strong, otherSigner), SuggestedExtensions.all(suggestions, "", SourcesToTrySortMode.BEST_FIT))
        assertEquals(listOf(worth), SuggestedExtensions.all(suggestions, "es", SourcesToTrySortMode.LANGUAGE))
    }

    @Test
    fun `nothing matches a row by the bare package name the tab never uses`() {
        val plain = ext("plain")
        val picked = pickPairs(
            available = listOf(plain),
            suggestions = listOf(suggestion(plain, 0.9, NonInstalledSuggestionReason.EvaluatedStrongFit)),
        )
        assertEquals(emptyList<Pair<Extension.Available, SourceEvaluationVerdict>>(), picked)
    }
}
// KMK <--
