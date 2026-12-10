// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui

import android.content.res.Configuration
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopModeDetectionTest {

    @Test
    fun returnsTrueForMultiWindowFreeformAndDexModes() {
        assertTrue(
            MainActivity.isDesktopOrFreeformEnvironment(
                isInMultiWindowMode = true,
                uiMode = Configuration.UI_MODE_TYPE_NORMAL,
                semDesktopModeEnabled = false,
                configurationDescription = ""
            )
        )
        assertTrue(
            MainActivity.isDesktopOrFreeformEnvironment(
                isInMultiWindowMode = false,
                uiMode = Configuration.UI_MODE_TYPE_DESK or Configuration.UI_MODE_NIGHT_YES,
                semDesktopModeEnabled = false,
                configurationDescription = ""
            )
        )
        assertTrue(
            MainActivity.isDesktopOrFreeformEnvironment(
                isInMultiWindowMode = false,
                uiMode = Configuration.UI_MODE_TYPE_NORMAL,
                semDesktopModeEnabled = true,
                configurationDescription = ""
            )
        )
        assertTrue(
            MainActivity.isDesktopOrFreeformEnvironment(
                isInMultiWindowMode = false,
                uiMode = Configuration.UI_MODE_TYPE_NORMAL,
                semDesktopModeEnabled = false,
                configurationDescription = "{1.0 ?mcc ?mnc [en_US] dexmode=standalone}"
            )
        )
    }

    @Test
    fun returnsFalseForStandardPhoneAndFullscreenTablet() {
        assertFalse(
            MainActivity.isDesktopOrFreeformEnvironment(
                isInMultiWindowMode = false,
                uiMode = Configuration.UI_MODE_TYPE_NORMAL or Configuration.UI_MODE_NIGHT_NO,
                semDesktopModeEnabled = false,
                configurationDescription = "{1.0 ?mcc ?mnc [en_US] sw800dp w1280dp h800dp}"
            )
        )
    }
}
