// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict

import android.app.Application
import io.github.dfortto.abdict.data.catalog.DictionaryCatalogRepository
import io.github.dfortto.abdict.data.catalog.FreeDictCatalogRepository
import io.github.dfortto.abdict.data.local.AppDatabase
import io.github.dfortto.abdict.data.repository.DictionaryRepository
import io.github.dfortto.abdict.domain.parser.DictionaryParserRegistry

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
}
