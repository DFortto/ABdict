// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui

import android.content.res.Configuration
import androidx.compose.ui.unit.dp
import io.github.dfortto.abdict.ui.popup.shouldFillStandaloneWindow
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

    @Test
    fun fillsStandaloneWindowOnlyForCompactDedicatedDexWindow() {
        assertTrue(
            shouldFillStandaloneWindow(
                isDesktopOrFreeform = true,
                isEmbeddedInCallerTask = false,
                maxWidth = 420.dp,
                maxHeight = 320.dp
            )
        )
        assertTrue(
            shouldFillStandaloneWindow(
                isDesktopOrFreeform = true,
                isEmbeddedInCallerTask = false,
                maxWidth = 500.dp,
                maxHeight = 440.dp
            )
        )
    }

    @Test
    fun usesFloatingCardOverlayWhenEmbeddedInBrowserOrLargeDexWindow() {
        // Navegador no Samsung DeX (isTaskRoot == false) em janela grande
        assertFalse(
            shouldFillStandaloneWindow(
                isDesktopOrFreeform = true,
                isEmbeddedInCallerTask = true,
                maxWidth = 960.dp,
                maxHeight = 640.dp
            )
        )
        // Navegador no Samsung DeX mesmo em janela reduzida
        assertFalse(
            shouldFillStandaloneWindow(
                isDesktopOrFreeform = true,
                isEmbeddedInCallerTask = true,
                maxWidth = 420.dp,
                maxHeight = 320.dp
            )
        )
        // Janela standalone no DeX redimensionada/maximizada acima do limite compacto
        assertFalse(
            shouldFillStandaloneWindow(
                isDesktopOrFreeform = true,
                isEmbeddedInCallerTask = false,
                maxWidth = 960.dp,
                maxHeight = 640.dp
            )
        )
        assertFalse(
            shouldFillStandaloneWindow(
                isDesktopOrFreeform = true,
                isEmbeddedInCallerTask = false,
                maxWidth = 501.dp,
                maxHeight = 320.dp
            )
        )
        assertFalse(
            shouldFillStandaloneWindow(
                isDesktopOrFreeform = true,
                isEmbeddedInCallerTask = false,
                maxWidth = 420.dp,
                maxHeight = 441.dp
            )
        )
        // Celular ou tablet em tela cheia normal
        assertFalse(
            shouldFillStandaloneWindow(
                isDesktopOrFreeform = false,
                isEmbeddedInCallerTask = false,
                maxWidth = 390.dp,
                maxHeight = 820.dp
            )
        )
    }
}
