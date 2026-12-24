// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.feature.copy

import android.accessibilityservice.AccessibilityService
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import io.github.dfortto.abdict.data.SafeLog
import io.github.dfortto.abdict.ui.MainActivity
import java.util.Locale

/**
 * Serviço de acessibilidade 100% offline exclusivo da variante `github`.
 *
 * Detecta quando o usuário aciona "Copiar" em outro aplicativo (via clique no botão/ação de cópia
 * no menu contextual + listener auxiliar do [ClipboardManager]) e abre a [MainActivity] com
 * [CopyAutoLookupFeature.EXTRA_AUTO_LOOKUP_CLIPBOARD] para leitura segura com foco de janela
 * (requisito do Android 10–16).
 */
class CopyLookupAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var clipboardManager: ClipboardManager? = null
    private var lastLaunchElapsedMs: Long = 0L
    private var pendingLaunchRunnable: Runnable? = null

    private val primaryClipChangedListener = ClipboardManager.OnPrimaryClipChangedListener {
        if (!shouldHandleCopyTrigger()) return@OnPrimaryClipChangedListener
        if (CopyAutoLookupFeatureProvider.guard.isWithinInternalCopyWindow()) {
            return@OnPrimaryClipChangedListener
        }
        schedulePopupLaunch(delayMs = CLIPBOARD_LISTENER_DELAY_MS)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboardManager = cm
        runCatching {
            cm?.addPrimaryClipChangedListener(primaryClipChangedListener)
        }.onFailure { err ->
            SafeLog.w("Failed to register clipboard listener in CopyLookupAccessibilityService", err)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (!shouldHandleCopyTrigger()) return

        val sourcePackage = event.packageName?.toString()
        if (sourcePackage == packageName) {
            return
        }

        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && isCopyActionEvent(event)) {
            if (CopyAutoLookupFeatureProvider.guard.isWithinInternalCopyWindow()) {
                return
            }
            schedulePopupLaunch(delayMs = COPY_CLICK_DELAY_MS)
        }
    }

    override fun onInterrupt() {
        cancelPendingLaunch()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cleanupListeners()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanupListeners()
        super.onDestroy()
    }

    private fun cleanupListeners() {
        cancelPendingLaunch()
        runCatching {
            clipboardManager?.removePrimaryClipChangedListener(primaryClipChangedListener)
        }
        clipboardManager = null
    }

    private fun cancelPendingLaunch() {
        pendingLaunchRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingLaunchRunnable = null
    }

    private fun shouldHandleCopyTrigger(): Boolean {
        val feature = CopyAutoLookupFeatureProvider.get()
        if (!feature.isEnabled(this)) return false
        return runCatching { Settings.canDrawOverlays(this) }.getOrDefault(false)
    }

    private fun schedulePopupLaunch(delayMs: Long) {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (nowElapsed - lastLaunchElapsedMs < LAUNCH_DEBOUNCE_MS) {
            return
        }
        cancelPendingLaunch()
        val task = Runnable {
            pendingLaunchRunnable = null
            launchPopupForClipboardLookup()
        }
        pendingLaunchRunnable = task
        mainHandler.postDelayed(task, delayMs)
    }

    private fun launchPopupForClipboardLookup() {
        if (!shouldHandleCopyTrigger()) return
        if (CopyAutoLookupFeatureProvider.guard.isWithinInternalCopyWindow()) return

        val nowElapsed = SystemClock.elapsedRealtime()
        if (nowElapsed - lastLaunchElapsedMs < LAUNCH_DEBOUNCE_MS) {
            return
        }
        lastLaunchElapsedMs = nowElapsed

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            action = CopyAutoLookupFeature.ACTION_AUTO_LOOKUP_CLIPBOARD
            putExtra(CopyAutoLookupFeature.EXTRA_AUTO_LOOKUP_CLIPBOARD, true)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
        }
        runCatching {
            startActivity(launchIntent)
        }.onFailure { err ->
            SafeLog.w("Failed to launch ABdict popup on copy", err)
        }
    }

    private fun isCopyActionEvent(event: AccessibilityEvent): Boolean {
        val viewId = runCatching {
            val node = event.source
            try {
                node?.viewIdResourceName
            } finally {
                @Suppress("DEPRECATION")
                runCatching { node?.recycle() }
            }
        }.getOrNull()

        val labels = buildList {
            event.contentDescription?.toString()?.let(::add)
            event.text?.forEach { cs -> cs?.toString()?.let(::add) }
        }

        return matchesCopyTrigger(viewIdResourceName = viewId, labels = labels)
    }

    companion object {
        private const val COPY_CLICK_DELAY_MS = 140L
        private const val CLIPBOARD_LISTENER_DELAY_MS = 80L
        private const val LAUNCH_DEBOUNCE_MS = 800L
        private const val MAX_COPY_LABEL_LENGTH = 28

        private val COPY_ACTION_KEYWORDS: Set<String> = setOf(
            "copy",
            "copiar",
            "copier",
            "kopieren",
            "copia",
            "копировать",
            "コピー",
            "복사",
            "复制",
            "複製",
            "نسخ",
            "कॉपी",
            "kopyala",
            "salin",
            "αντιγραφή",
            "העתק",
            "העתקה",
            "কপি"
        )

        internal fun matchesCopyTrigger(
            viewIdResourceName: String?,
            labels: List<String>
        ): Boolean {
            val normalizedId = viewIdResourceName?.trim()?.lowercase(Locale.ROOT)
            if (normalizedId != null &&
                (normalizedId == "android:id/copy" ||
                    normalizedId.endsWith(":id/copy") ||
                    normalizedId.endsWith(":id/floating_toolbar_menu_item_copy") ||
                    normalizedId == "copy")
            ) {
                return true
            }

            return labels.any { raw ->
                val cleaned = raw.trim().lowercase(Locale.ROOT)
                if (cleaned.isEmpty() || cleaned.length > MAX_COPY_LABEL_LENGTH) {
                    false
                } else {
                    cleaned in COPY_ACTION_KEYWORDS ||
                        COPY_ACTION_KEYWORDS.any { keyword ->
                            cleaned.startsWith("$keyword ") || cleaned.endsWith(" $keyword")
                        }
                }
            }
        }
    }
}
