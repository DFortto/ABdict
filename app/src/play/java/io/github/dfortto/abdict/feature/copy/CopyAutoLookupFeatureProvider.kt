// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.feature.copy

import android.app.Activity
import android.content.Context

/**
 * Implementação no-op para a variante `play` (Google Play Store).
 * Não referencia serviços de acessibilidade nem permissões de sobreposição.
 */
object CopyAutoLookupFeatureProvider {

    private val noOpFeature: CopyAutoLookupFeature = object : CopyAutoLookupFeature {
        override val isSupported: Boolean = false

        override fun isEnabled(context: Context): Boolean = false

        override fun setEnabled(context: Context, enabled: Boolean) = Unit

        override fun hasRequiredPermissions(context: Context): Boolean = false

        override fun openPermissionSettings(activity: Activity) = Unit

        override fun markInternalCopy(text: String) = Unit
    }

    fun get(): CopyAutoLookupFeature = noOpFeature
}
