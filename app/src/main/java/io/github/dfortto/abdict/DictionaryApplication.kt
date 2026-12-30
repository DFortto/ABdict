// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.StrictMode
import io.github.dfortto.abdict.data.catalog.DictionaryCatalogRepository
import io.github.dfortto.abdict.data.catalog.FreeDictCatalogRepository
import io.github.dfortto.abdict.data.local.AppDatabase
import io.github.dfortto.abdict.data.repository.DictionaryRepository
import io.github.dfortto.abdict.domain.parser.DictionaryParserRegistry

class DictionaryApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG && !isRunningUnderUnitTest()) {
            enableDebugStrictMode()
        }
    }

    private fun enableDebugStrictMode() {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectCustomSlowCalls()
                .penaltyLog()
                .penaltyFlashScreen()
                .build()
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectLeakedSqlLiteObjects()
                .detectActivityLeaks()
                .penaltyLog()
                .build()
        )

        // Pré-aquece apenas o SharedPreferences de UI sob allowThreadDiskReads() para evitar
        // falso positivo inevitável do framework na inicialização, restaurando a política logo em seguida.
        val previousPolicy = StrictMode.allowThreadDiskReads()
        try {
            getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
        } finally {
            StrictMode.setThreadPolicy(previousPolicy)
        }
    }

    private fun isRunningUnderUnitTest(): Boolean {
        return "robolectric".equals(Build.FINGERPRINT, ignoreCase = true)
    }

    val database: AppDatabase by lazy {
        AppDatabase.getInstance(this)
    }

    val parserRegistry: DictionaryParserRegistry by lazy {
        DictionaryParserRegistry(
            parsers = DictionaryParserRegistry.defaultParsers(
                cacheRootProvider = { cacheDir }
            )
        )
    }

    val repository: DictionaryRepository by lazy {
        DictionaryRepository(
            database = database,
            dao = database.dictionaryDao(),
            savedWordDao = database.savedWordDao(),
            parserRegistry = parserRegistry,
            cacheRootProvider = { cacheDir }
        )
    }

    val freeDictCatalogRepository: FreeDictCatalogRepository by lazy {
        FreeDictCatalogRepository(
            cacheRootProvider = { cacheDir }
        )
    }

    val dictionaryCatalogRepository: DictionaryCatalogRepository by lazy {
        DictionaryCatalogRepository(
            cacheRootProvider = { cacheDir },
            freeDictRepository = freeDictCatalogRepository
        )
    }

    private companion object {
        private const val UI_PREFS_NAME = "dict_ui_prefs"
    }
}
