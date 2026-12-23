package eu.kanade.tachiyomi.ui.browse.extension

import eu.kanade.domain.extension.interactor.GetExtensionLanguages
import eu.kanade.domain.source.service.SourcePreferences
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ExtensionFilterRetryTest {
    @Test
    fun failedFirstLoadCanRetryWithoutStartingDuplicateCollectors() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val preferences = mockk<SourcePreferences>()
            every { preferences.enabledLanguages.changes() } returns flowOf(setOf("en"))
            val languages = mockk<GetExtensionLanguages>()
            every { languages.subscribe() } returnsMany listOf(
                flow { error("test failure") },
                flowOf(listOf("en", "es")),
            )
            val model = ExtensionFilterScreenModel(preferences, languages, mockk())
            assertEquals(ExtensionFilterState.Failed, model.state.value)
            model.retry()
            model.retry()
            val result = model.state.value as ExtensionFilterState.Success
            assertEquals(listOf("en", "es"), result.languages)
            assertEquals(setOf("en"), result.enabledLanguages)
            verify(exactly = 2) { languages.subscribe() }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
