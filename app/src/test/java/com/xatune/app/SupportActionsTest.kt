package com.xatune.app

import com.xatune.app.platform.SupportActions
import com.xatune.app.platform.WechatLaunchResult
import com.xatune.app.ui.parentPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportActionsTest {
    @Test
    fun supportPageNavigatesBackToSettings() {
        assertEquals("settings", parentPage("support"))
    }

    @Test
    fun openWechatPrefersScannerThenFallsBackToHomeAndReportsNotInstalled() {
        assertEquals(
            WechatLaunchResult.NOT_INSTALLED,
            SupportActions.dispatchWechatLaunch(
                hasHomeIntent = false,
                tryStartScanner = { true },
                tryStartHome = { true }
            )
        )

        var homeTried = false
        assertEquals(
            WechatLaunchResult.OPENED_SCANNER,
            SupportActions.dispatchWechatLaunch(
                hasHomeIntent = true,
                tryStartScanner = { true },
                tryStartHome = { homeTried = true; true }
            )
        )
        assertFalse(homeTried)

        var scannerTried = false
        assertEquals(
            WechatLaunchResult.OPENED_HOME,
            SupportActions.dispatchWechatLaunch(
                hasHomeIntent = true,
                tryStartScanner = { scannerTried = true; false },
                tryStartHome = { true }
            )
        )
        assertTrue(scannerTried)

        assertEquals(
            WechatLaunchResult.FAILED,
            SupportActions.dispatchWechatLaunch(
                hasHomeIntent = true,
                tryStartScanner = { false },
                tryStartHome = { false }
            )
        )
    }

    @Test
    fun wechatConstantsMatchOfficialPackageAndShortcutExtra() {
        assertEquals("com.tencent.mm", SupportActions.WECHAT_PACKAGE)
        assertEquals("com.tencent.mm.ui.LauncherUI", SupportActions.WECHAT_LAUNCHER_ACTIVITY)
        assertEquals("LauncherUI.From.Scaner.Shortcut", SupportActions.WECHAT_SCAN_SHORTCUT_EXTRA)
    }
}
