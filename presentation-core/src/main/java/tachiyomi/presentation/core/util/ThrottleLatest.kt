package tachiyomi.presentation.core.util

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.transform

/**
 * Passes on at most one value per [periodMillis] and always the latest one.
 *
 * Unlike `sample`, which wakes up every period for as long as it is collected, this does nothing until a value arrives.
 * Scroll bars are collected for as long as their page exists, also under other pages and while the app is in the
 * background, where Android closes apps that keep using the processor.
 */
fun <T> Flow<T>.throttleLatest(periodMillis: Long): Flow<T> = conflate().transform {
    emit(it)
    delay(periodMillis)
}
