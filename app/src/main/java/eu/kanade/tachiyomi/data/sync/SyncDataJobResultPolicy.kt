package eu.kanade.tachiyomi.data.sync

/** Bounds ordinary sync retries while keeping cancellation outside the failure path. */
internal object SyncDataJobResultPolicy {
    sealed interface Outcome {
        data object ContinueLibraryRefresh : Outcome
        data object Retry : Outcome
        data object Failure : Outcome
    }

    fun classify(
        runAttemptCount: Int,
        maxAttempts: Int,
        beforeLibraryRefresh: Boolean = false,
        authorizationRequired: Boolean = false,
    ): Outcome = when {
        beforeLibraryRefresh -> Outcome.ContinueLibraryRefresh
        authorizationRequired || runAttemptCount >= maxAttempts -> Outcome.Failure
        else -> Outcome.Retry
    }
}
