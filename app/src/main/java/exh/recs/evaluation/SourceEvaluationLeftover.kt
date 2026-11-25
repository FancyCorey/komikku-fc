package exh.recs.evaluation

import tachiyomi.core.common.preference.Preference

internal data class SourceEvaluationLeftover(
    val packageName: String,
    val signer: String,
    val versionCode: Long? = null,
) {
    fun matches(packageName: String, signer: String, versionCode: Long): Boolean =
        this.packageName == packageName &&
            (this.signer.isEmpty() || this.signer == signer) &&
            (this.versionCode == null || this.versionCode == versionCode)

    companion object {
        private val lock = Any()

        fun parse(raw: String): List<SourceEvaluationLeftover> = raw.lineSequence()
            .filter { it.isNotBlank() }
            .map { value ->
                val fields = value.split('|', limit = 3)
                SourceEvaluationLeftover(fields[0], fields.getOrElse(1) { "" }, fields.getOrNull(2)?.toLongOrNull())
            }
            .distinct()
            .toList()

        fun add(preference: Preference<String>, target: SourceEvaluationLeftover) = synchronized(lock) {
            val entries = parse(preference.get()).filterNot {
                it.packageName == target.packageName && (it.signer.isEmpty() || it.signer == target.signer)
            }
            write(preference, entries + target)
        }

        fun remove(preference: Preference<String>, target: SourceEvaluationLeftover) = synchronized(lock) {
            write(preference, parse(preference.get()) - target)
        }

        private fun write(preference: Preference<String>, entries: List<SourceEvaluationLeftover>) {
            preference.set(
                entries.distinct().joinToString("\n") {
                    listOfNotNull(it.packageName, it.signer.takeIf { signer -> signer.isNotEmpty() || it.versionCode != null }, it.versionCode)
                        .joinToString("|")
                },
            )
        }
    }
}
