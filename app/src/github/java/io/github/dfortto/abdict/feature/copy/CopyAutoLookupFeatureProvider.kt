// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.feature.copy

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import io.github.dfortto.abdict.data.SafeLog

/**
 * Implementação exclusiva da variante `github` para consulta automática ao copiar texto.
 */
object CopyAutoLookupFeatureProvider {

    private const val PREFS_NAME = "abdict_copy_auto_lookup"
    private const val KEY_AUTO_LOOKUP_ENABLED = "auto_lookup_on_copy_enabled"

    internal val guard = CopyLookupGuard()

    private val githubFeature: CopyAutoLookupFeature = object : CopyAutoLookupFeature {
        override val isSupported: Boolean = true

        override fun isEnabled(context: Context): Boolean {
            return context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_AUTO_LOOKUP_ENABLED, false)
        }

        override fun setEnabled(context: Context, enabled: Boolean) {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_AUTO_LOOKUP_ENABLED, enabled)
                .apply()
        }

        override fun hasOverlayPermission(context: Context): Boolean {
            return runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
        }

        override fun hasAccessibilityPermission(context: Context): Boolean {
            return isAccessibilityServiceEnabled(context)
        }

        override fun hasRequiredPermissions(context: Context): Boolean {
            return hasOverlayPermission(context) && hasAccessibilityPermission(context)
        }

        override fun openPermissionSettings(activity: Activity) {
            if (!hasOverlayPermission(activity)) {
                openOverlayPermissionSettings(activity)
            } else {
                openAccessibilityPermissionSettings(activity)
            }
        }

        override fun openOverlayPermissionSettings(activity: Activity) {
            val packageUri = Uri.parse("package:${activity.packageName}")
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri)
            runCatching {
                activity.startActivity(intent)
            }.onFailure { err ->
                SafeLog.w("Unable to open overlay permission settings", err)
                runCatching {
                    activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
                }
            }
        }

        override fun openAccessibilityPermissionSettings(activity: Activity) {
            runCatching {
                activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }.onFailure { err ->
                SafeLog.w("Unable to open accessibility settings", err)
            }
        }

        override fun markInternalCopy(text: String) {
            guard.markInternalCopy(text)
        }

        override fun validateCopiedLookupText(rawText: String?, nowMs: Long): String? {
            return guard.validateAndAccept(rawText, nowMs)
        }
    }

    fun get(): CopyAutoLookupFeature = githubFeature

    internal fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val expectedComponent = ComponentName(
            context.applicationContext,
            CopyLookupAccessibilityService::class.java
        )
        val enabledServices = runCatching {
            Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
        }.getOrNull().orEmpty()

        if (enabledServices.isBlank()) return false

        val flattenedFull = expectedComponent.flattenToString()
        val flattenedShort = expectedComponent.flattenToShortString()
        return enabledServices
            .split(':')
            .any { entry ->
                val trimmed = entry.trim()
                trimmed.equals(flattenedFull, ignoreCase = true) ||
                    trimmed.equals(flattenedShort, ignoreCase = true) ||
                    ComponentName.unflattenFromString(trimmed) == expectedComponent
            }
    }
}
