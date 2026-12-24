// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.feature.copy

import io.github.dfortto.abdict.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubFlavorCopyAutoLookupTest {

    @Test
    fun githubFlavorEnablesCopyAutoLookupFeature() {
        val feature = CopyAutoLookupFeatureProvider.get()
        assertTrue(BuildConfig.HAS_COPY_AUTO_LOOKUP)
        assertTrue(feature.isSupported)
        CopyAutoLookupFeatureProvider.guard.reset()
        assertEquals("arrangement", feature.validateCopiedLookupText("“arrangement”", nowMs = 5_000L))
    }

    @Test
    fun accessibilityTriggerMatchesCopyIdsAndLocalizedLabelsOnly() {
        assertTrue(CopyLookupAccessibilityService.matchesCopyTrigger("android:id/copy", emptyList()))
        assertTrue(CopyLookupAccessibilityService.matchesCopyTrigger("com.example:id/copy", emptyList()))
        assertTrue(CopyLookupAccessibilityService.matchesCopyTrigger(null, listOf("Copy")))
        assertTrue(CopyLookupAccessibilityService.matchesCopyTrigger(null, listOf("Copiar")))
        assertTrue(CopyLookupAccessibilityService.matchesCopyTrigger(null, listOf("Kopieren")))
        assertTrue(CopyLookupAccessibilityService.matchesCopyTrigger(null, listOf("コピー")))
        assertTrue(CopyLookupAccessibilityService.matchesCopyTrigger(null, listOf("Copy text")))

        assertFalse(CopyLookupAccessibilityService.matchesCopyTrigger("android:id/share", listOf("Share")))
        assertFalse(CopyLookupAccessibilityService.matchesCopyTrigger(null, listOf("Select all")))
        assertFalse(
            CopyLookupAccessibilityService.matchesCopyTrigger(
                null,
                listOf("This is a long sentence that mentions copy inside a paragraph")
            )
        )
    }
}
