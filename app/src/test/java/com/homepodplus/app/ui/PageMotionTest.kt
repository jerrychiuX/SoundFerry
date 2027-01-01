package com.homepodplus.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PageMotionTest {
    @Test
    fun directionFollowsHierarchy() {
        assertEquals(PageMotion.TAB, pageMotion(null, SettingsPage.MAIN))
        assertEquals(PageMotion.TAB, pageMotion(SettingsPage.CREDITS, null))
        assertEquals(PageMotion.FORWARD, pageMotion(null, SettingsPage.PLAYBACK))
        assertEquals(PageMotion.FORWARD, pageMotion(SettingsPage.ABOUT, SettingsPage.CREDITS))
        assertEquals(PageMotion.BACK, pageMotion(SettingsPage.CREDITS, SettingsPage.ABOUT))
        assertEquals(PageMotion.BACK, pageMotion(SettingsPage.PLAYBACK, SettingsPage.MAIN))
    }
}
