// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data

import android.util.Log

/**
 * Logger tolerante a ambientes JVM (testes unitários), onde `android.util.Log` não está disponível.
 * Nunca lança exceção.
 */
object SafeLog {
    private const val TAG = "ABdict"

    fun w(message: String, throwable: Throwable? = null) {
        try {
            if (throwable != null) Log.w(TAG, message, throwable) else Log.w(TAG, message)
        } catch (_: Throwable) {
            // Ambiente sem Android framework (testes JVM): ignora.
        }
    }

    fun e(message: String, throwable: Throwable? = null) {
        try {
            if (throwable != null) Log.e(TAG, message, throwable) else Log.e(TAG, message)
        } catch (_: Throwable) {
            // Ambiente sem Android framework (testes JVM): ignora.
        }
    }
}
