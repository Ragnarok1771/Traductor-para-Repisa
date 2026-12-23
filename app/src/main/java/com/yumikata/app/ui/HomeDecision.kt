package com.yumikata.app.ui

/**
 * What the steady-state home should do to the tab surface, decided purely from
 * the readiness transition. The Activity executes the [HomeAction] and persists
 * the returned [HomeDecision.restoredTab].
 *
 * Traductor 0.3.0: the home control panel sits above the results area on both
 * single- and dual-screen devices, so the app always opens directly on the
 * Translate home with no forced Settings detour.
 */
sealed interface HomeAction {
    /** Single-screen legacy action, kept for source compatibility. */
    object ForceSettings : HomeAction

    /** Select [tab] (a restored excursion tab, or the entry default). */
    data class ShowTab(val tab: Tab) : HomeAction

    /** Leave the current tab alone (a plain resume). */
    object KeepTab : HomeAction
}

/** [action] plus the new value of the one-shot `restoredTab`. */
data class HomeDecision(val action: HomeAction, val restoredTab: Tab?)

fun decideHome(
    prev: AppReadiness?,
    home: AppReadiness.Home,
    restoredTab: Tab?,
    requiresA11y: Boolean,
): HomeDecision = when (home) {
    AppReadiness.Home.SINGLE_SCREEN -> HomeDecision(
        HomeAction.ShowTab(restoredTab ?: Tab.TRANSLATE),
        restoredTab = null,
    )

    AppReadiness.Home.DUAL -> when {
        prev !is AppReadiness.Ready -> HomeDecision(
            HomeAction.ShowTab(restoredTab ?: Tab.TRANSLATE),
            restoredTab = null,
        )

        else -> HomeDecision(HomeAction.KeepTab, restoredTab)
    }
}
