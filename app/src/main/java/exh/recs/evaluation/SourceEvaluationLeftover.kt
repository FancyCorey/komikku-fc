package exh.recs.evaluation

import eu.kanade.tachiyomi.extension.util.InstalledExtensionIdentity
import tachiyomi.core.common.preference.Preference

internal data class SourceEvaluationLeftover(
    val packageName: String,
    val signer: String,
    val versionCode: Long? = null,
    val crashInstallUpdatedAt: Long? = null,
) {
    fun matches(packageName: String, signer: String, versionCode: Long): Boolean =
        this.packageName == packageName &&
            (this.signer.isEmpty() || this.signer == signer) &&
            (this.versionCode == null || this.versionCode == versionCode)

    fun matchesCrashInstall(installed: InstalledExtensionIdentity): Boolean =
        crashInstallUpdatedAt != null && crashInstallUpdatedAt == installed.sharedLastUpdateTime &&
            signer == installed.signer && versionCode == installed.versionCode && packageName == installed.packageName

    companion object {
        private val lock = Any()

        fun parse(raw: String): List<SourceEvaluationLeftover> = raw.lineSequence()
            .filter { it.isNotBlank() }
            .map { value ->
                val fields = value.split('|', limit = 4)
                SourceEvaluationLeftover(
                    fields[0],
                    fields.getOrElse(1) { "" },
                    fields.getOrNull(2)?.toLongOrNull(),
                    fields.getOrNull(3)?.toLongOrNull(),
                )
            }
            .distinct()
            .toList()

        fun add(preference: Preference<String>, target: SourceEvaluationLeftover) = synchronized(lock) {
            val entries = parse(preference.get()).filterNot {
                it.packageName == target.packageName && (it.signer.isEmpty() || it.signer == target.signer)
            }
            val next = encode(entries + target)
            if (target.crashInstallUpdatedAt != null) {
                // The probe marker can be cleared only after its load block survives process death.
                check(preference.commit(next)) { "Could not persist recovered extension quarantine" }
            } else {
                preference.set(next)
            }
        }

        fun remove(preference: Preference<String>, target: SourceEvaluationLeftover) = synchronized(lock) {
            preference.set(encode(parse(preference.get()) - target))
        }

        private fun encode(entries: List<SourceEvaluationLeftover>): String =
            entries.distinct().joinToString("\n") {
                listOfNotNull(
                    it.packageName,
                    it.signer.takeIf { signer -> signer.isNotEmpty() || it.versionCode != null },
                    it.versionCode,
                    it.crashInstallUpdatedAt,
                ).joinToString("|")
            }
    }
}
