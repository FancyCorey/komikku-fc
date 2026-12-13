package exh.recs.settings

import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.Navigator
import eu.kanade.presentation.more.settings.screen.SettingsTrackingScreen

// KMK v0.9.4
/**
 * Links between Settings › Tracking and For You › Groups and ratings, which each hold half of the group tracking
 * settings. Following a link back to the screen you came from returns to it instead of stacking another copy,
 * so Back always leads where you started.
 */
internal object SettingsCrossLinks {
    /** Opens Groups and ratings at the group tracking switch. */
    fun openGroupsAndRatings(navigator: Navigator) = navigator.openOrReturn(
        isTarget = { it is RecommendationDiagnosticsSettingsScreen },
    ) {
        RecommendationDiagnosticsSettingsScreen(
            anchor = "confirmed_tracked_version_local_tracking_propagation",
            section = RecommendationDiagnosticsSection.LINKED_VERSIONS,
        )
    }

    fun openTracking(navigator: Navigator) = navigator.openOrReturn(isTarget = { it === SettingsTrackingScreen }) {
        SettingsTrackingScreen
    }

    private fun Navigator.openOrReturn(isTarget: (Screen) -> Boolean, create: () -> Screen) {
        val previous = items.getOrNull(items.lastIndex - 1)
        if (previous != null && isTarget(previous)) pop() else push(create())
    }
}
