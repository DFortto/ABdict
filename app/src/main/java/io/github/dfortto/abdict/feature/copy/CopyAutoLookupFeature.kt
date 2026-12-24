// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.feature.copy

import android.app.Activity
import android.content.Context

/**
 * Contrato de arquitetura para o recurso opcional de abertura automática ao copiar texto.
 *
 * - Na variante `play`, a implementação é um stub no-op (`isSupported = false`) sem nenhuma
 *   permissão nem referência a serviços de acessibilidade ou sobreposição.
 * - Na variante `github`, a implementação habilita o monitoramento 100% offline controlado
 *   explicitamente pelo usuário no menu de 3 pontos (⋮).
 */
interface CopyAutoLookupFeature {

    val isSupported: Boolean

    fun isEnabled(context: Context): Boolean

    fun setEnabled(context: Context, enabled: Boolean)

    fun hasRequiredPermissions(context: Context): Boolean

    fun hasOverlayPermission(context: Context): Boolean = false

    fun hasAccessibilityPermission(context: Context): Boolean = false

    fun openPermissionSettings(activity: Activity)

    fun openOverlayPermissionSettings(activity: Activity) = openPermissionSettings(activity)

    fun openAccessibilityPermissionSettings(activity: Activity) = openPermissionSettings(activity)

    fun markInternalCopy(text: String)

    fun validateCopiedLookupText(
        rawText: String?,
        nowMs: Long = System.currentTimeMillis()
    ): String? = null

    companion object {
        const val ACTION_AUTO_LOOKUP_CLIPBOARD = "io.github.dfortto.abdict.action.AUTO_LOOKUP_CLIPBOARD"
        const val EXTRA_AUTO_LOOKUP_CLIPBOARD = "io.github.dfortto.abdict.extra.AUTO_LOOKUP_CLIPBOARD"
    }
}
