package com.yumikata.app.ui

import com.yumikata.app.ui.AppReadiness.Home
import com.yumikata.app.ui.AppReadiness.Ready
import com.yumikata.app.ui.AppReadiness.Onboarding
import com.yumikata.app.ui.AppReadiness.Step
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Truth-table coverage of the pure home-routing decision.
 * Traductor 0.3.0: both single-screen and dual-screen cold entry open the
 * Translate home directly (control panel + results); Settings is never forced.
 */
class HomeDecisionTest {

    private val dual = Ready(Home.DUAL)
    private val single = Ready(Home.SINGLE_SCREEN)

    @Test
    fun `single entry opens Translate home directly`() {
        assertEquals(
            HomeDecision(HomeAction.ShowTab(Tab.TRANSLATE), restoredTab = null),
            decideHome(dual, Home.SINGLE_SCREEN, restoredTab = null, requiresA11y = false),
        )
        assertEquals(
            HomeDecision(HomeAction.ShowTab(Tab.REGIONS), restoredTab = null),
            decideHome(dual, Home.SINGLE_SCREEN, restoredTab = Tab.REGIONS, requiresA11y = false),
        )
        assertEquals(
            HomeDecision(HomeAction.ShowTab(Tab.TRANSLATE), restoredTab = null),
            decideHome(null, Home.SINGLE_SCREEN, restoredTab = null, requiresA11y = false),
        )
    }

    @Test
    fun `dual from recreation re-selects the saved tab and consumes it`() {
        assertEquals(
            HomeDecision(HomeAction.ShowTab(Tab.REGIONS), restoredTab = null),
            decideHome(null, Home.DUAL, restoredTab = Tab.REGIONS, requiresA11y = false),
        )
    }

    @Test
    fun `dual entry default is Translate home regardless of capture backend`() {
        assertEquals(
            HomeDecision(HomeAction.ShowTab(Tab.TRANSLATE), restoredTab = null),
            decideHome(null, Home.DUAL, restoredTab = null, requiresA11y = false),
        )
        assertEquals(
            HomeDecision(HomeAction.ShowTab(Tab.TRANSLATE), restoredTab = null),
            decideHome(null, Home.DUAL, restoredTab = null, requiresA11y = true),
        )
    }

    @Test
    fun `dual leaving onboarding picks the entry default`() {
        assertEquals(
            HomeDecision(HomeAction.ShowTab(Tab.TRANSLATE), restoredTab = null),
            decideHome(Onboarding(Step.CAPTURE), Home.DUAL, restoredTab = null, requiresA11y = false),
        )
    }

    @Test
    fun `plain dual resume keeps the current tab`() {
        assertEquals(
            HomeDecision(HomeAction.KeepTab, restoredTab = null),
            decideHome(dual, Home.DUAL, restoredTab = null, requiresA11y = false),
        )
        assertEquals(
            HomeDecision(HomeAction.KeepTab, restoredTab = Tab.TRANSLATE),
            decideHome(dual, Home.DUAL, restoredTab = Tab.TRANSLATE, requiresA11y = false),
        )
    }
}
