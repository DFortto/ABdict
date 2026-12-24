// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.feature.copy

import io.github.dfortto.abdict.BuildConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PlayFlavorCopyAutoLookupTest {

    @Test
    fun playFlavorDisablesCopyAutoLookupCompletely() {
        val feature = CopyAutoLookupFeatureProvider.get()
        assertFalse(BuildConfig.HAS_COPY_AUTO_LOOKUP)
        assertFalse(feature.isSupported)
        assertNull(feature.validateCopiedLookupText("arrangement"))
    }
}
