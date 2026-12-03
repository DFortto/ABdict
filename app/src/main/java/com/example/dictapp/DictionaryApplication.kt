// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package com.example.dictapp

import android.app.Application
import com.example.dictapp.data.local.AppDatabase
import com.example.dictapp.data.repository.DictionaryRepository
import com.example.dictapp.domain.parser.DictionaryParserRegistry

class DictionaryApplication : Application() {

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
}
