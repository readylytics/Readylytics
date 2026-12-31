package app.readylytics.health.ui.scaffold

import org.junit.Test

class MainNavHostTransitionsTest {
    @Test
    fun `shouldShowBottomBar returns true when currentDestination is null`() {
        org.junit.Assert.assertTrue(shouldShowBottomBar(null))
    }
}
