// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui

import android.content.SharedPreferences
import io.github.dfortto.abdict.data.catalog.FreeDictCatalogRepository
import io.github.dfortto.abdict.data.catalog.OnboardingCatalogFilter
import io.github.dfortto.abdict.data.catalog.prioritizeCatalogForOnboarding
import io.github.dfortto.abdict.data.local.dao.DictionaryDao
import io.github.dfortto.abdict.data.local.dao.SavedWordDao
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.data.local.entity.DictionaryEntryEntity
import io.github.dfortto.abdict.data.local.entity.SavedWordEntity
import io.github.dfortto.abdict.data.local.model.DictionarySearchResult
import io.github.dfortto.abdict.data.repository.DictionaryRepository
import io.github.dfortto.abdict.domain.parser.DictionaryParserRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingFlowTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `hasCompletedOnboarding prevents onboarding from showing again after skip or completion`() {
        val prefs = InMemorySharedPreferences()
        val repository = createDummyRepository()

        // 1. Primeira abertura normal pelo ícone do launcher -> exibe onboarding
        val firstSessionVm = DictionaryViewModel(repository = repository, uiPrefs = prefs)
        assertFalse(firstSessionVm.hasCompletedOnboarding.value)

        firstSessionVm.handleLaunchIntent(
            selectedProcessText = null,
            isReadOnly = true,
            isProcessTextIntent = false
        )
        assertTrue(firstSessionVm.shouldShowOnboarding.value)

        // 2. Usuário pula ou conclui o onboarding -> flag gravada como true
        firstSessionVm.completeOnboarding()
        assertTrue(firstSessionVm.hasCompletedOnboarding.value)
        assertFalse(firstSessionVm.shouldShowOnboarding.value)
        assertTrue(prefs.getBoolean(DictionaryViewModel.PREF_HAS_COMPLETED_ONBOARDING, false))

        // 3. Reabertura na mesma sessão ou em uma nova instância do ViewModel -> nunca mais exibe
        firstSessionVm.handleLaunchIntent(
            selectedProcessText = null,
            isReadOnly = true,
            isProcessTextIntent = false
        )
        assertFalse(firstSessionVm.shouldShowOnboarding.value)

        val secondSessionVm = DictionaryViewModel(repository = repository, uiPrefs = prefs)
        assertTrue(secondSessionVm.hasCompletedOnboarding.value)
        secondSessionVm.handleLaunchIntent(
            selectedProcessText = null,
            isReadOnly = true,
            isProcessTextIntent = false
        )
        assertFalse(secondSessionVm.shouldShowOnboarding.value)
    }

    @Test
    fun `ACTION_PROCESS_TEXT never blocks with onboarding even on first use`() {
        val prefs = InMemorySharedPreferences()
        val vm = DictionaryViewModel(repository = createDummyRepository(), uiPrefs = prefs)

        // Primeiro uso do usuário ocorre direto via seleção de texto (ACTION_PROCESS_TEXT)
        vm.handleLaunchIntent(
            selectedProcessText = "alexandria",
            isReadOnly = true,
            isProcessTextIntent = true
        )

        assertFalse(vm.shouldShowOnboarding.value)
        assertFalse(vm.hasCompletedOnboarding.value)
        assertEquals("alexandria", vm.searchQuery.value)

        // Quando abrir normalmente pelo ícone do launcher depois, o onboarding ainda aparece
        vm.handleLaunchIntent(
            selectedProcessText = null,
            isReadOnly = true,
            isProcessTextIntent = false
        )
        assertTrue(vm.shouldShowOnboarding.value)
    }

    @Test
    fun `prioritizeCatalogForOnboarding boosts pairs matching system locale and applies filters`() {
        val sampleJson = """
            [
              {
                "name": "eng-deu",
                "headwords": 150000,
                "releases": [{ "platform": "stardict", "size": 12000000, "URL": "https://download.freedict.org/eng-deu.tar.xz" }]
              },
              {
                "name": "eng-eng",
                "headwords": 20000,
                "releases": [{ "platform": "stardict", "size": 2000000, "URL": "https://download.freedict.org/eng-eng.tar.xz" }]
              },
              {
                "name": "deu-por",
                "headwords": 21000,
                "releases": [{ "platform": "stardict", "size": 1100000, "URL": "https://download.freedict.org/deu-por.tar.xz" }]
              },
              {
                "name": "por-eng",
                "headwords": 38000,
                "releases": [{ "platform": "stardict", "size": 2100000, "URL": "https://download.freedict.org/por-eng.tar.xz" }]
              },
              {
                "name": "eng-por",
                "headwords": 41000,
                "releases": [{ "platform": "stardict", "size": 2400000, "URL": "https://download.freedict.org/eng-por.tar.xz" }]
              },
              {
                "name": "afr-deu",
                "headwords": 3800,
                "releases": [{ "platform": "stardict", "size": 180000, "URL": "https://download.freedict.org/afr-deu.tar.xz" }]
              }
            ]
        """.trimIndent()

        val ptBrLocale = Locale.forLanguageTag("pt-BR")
        val catalog = FreeDictCatalogRepository.parseCatalogJson(sampleJson, ptBrLocale)

        val allPrioritized = prioritizeCatalogForOnboarding(
            entries = catalog,
            locale = ptBrLocale,
            filter = OnboardingCatalogFilter.ALL
        )
        // Em pt-BR, eng-por vem 1º, por-eng 2º, deu-por 3º
        assertEquals(
            listOf("eng-por", "por-eng", "deu-por", "eng-deu", "afr-deu", "eng-eng"),
            allPrioritized.map { it.pairCode }
        )

        val bilingualOnly = prioritizeCatalogForOnboarding(
            entries = catalog,
            locale = ptBrLocale,
            filter = OnboardingCatalogFilter.BILINGUAL
        )
        assertFalse(bilingualOnly.any { it.pairCode == "eng-eng" })
        assertEquals("eng-por", bilingualOnly.first().pairCode)

        val popularOnly = prioritizeCatalogForOnboarding(
            entries = catalog,
            locale = ptBrLocale,
            filter = OnboardingCatalogFilter.POPULAR
        )
        assertEquals(
            listOf("eng-por", "por-eng", "deu-por", "eng-deu"),
            popularOnly.map { it.pairCode }
        )
    }

    private fun createDummyRepository(): DictionaryRepository = DictionaryRepository(
        database = null,
        dao = NoOpDictionaryDao(),
        savedWordDao = NoOpSavedWordDao(),
        parserRegistry = DictionaryParserRegistry()
    )

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = LinkedHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(data)
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            data[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = values
            }
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }
            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = null
            }
            override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) data.clear()
                for ((k, v) in pending) {
                    if (v == null) data.remove(k) else data[k] = v
                }
            }
        }
    }

    private class NoOpDictionaryDao : DictionaryDao {
        override suspend fun insertDictionary(dictionary: DictionaryEntity): Long = 1L
        override suspend fun insertEntries(entries: List<DictionaryEntryEntity>) = Unit
        override suspend fun updateDictionaryEntryCount(dictionaryId: Long, count: Int) = Unit
        override suspend fun getMaxDisplayOrder(): Int? = null
        override suspend fun updateDictionaryDisplayOrder(dictionaryId: Long, displayOrder: Int) = Unit
        override suspend fun updateDictionaryEnabled(dictionaryId: Long, isEnabled: Boolean) = Unit
        override fun observeDictionaries(): Flow<List<DictionaryEntity>> = flowOf(emptyList())
        override suspend fun findDictionaryByCode(code: String): DictionaryEntity? = null
        override suspend fun countAllEntries(): Long = 0L
        override fun searchEntriesFts(
            ftsQuery: String,
            exactTerm: String,
            dictionaryId: Long?,
            limit: Int
        ): Flow<List<DictionarySearchResult>> = flowOf(emptyList())
        override suspend fun lookupPopupEntriesFts(
            ftsQuery: String,
            exactTerm: String,
            dictionaryId: Long?,
            limit: Int
        ): List<DictionarySearchResult> = emptyList()
        override fun observeRecentOrAlphabeticalEntries(
            dictionaryId: Long?,
            limit: Int
        ): Flow<List<DictionarySearchResult>> = flowOf(emptyList())
        override suspend fun deleteDictionary(dictionaryId: Long) = Unit
        override suspend fun deleteDictionaryByCode(code: String) = Unit
        override suspend fun optimizeFtsIndex() = Unit
    }

    private class NoOpSavedWordDao : SavedWordDao {
        override suspend fun insertSavedWord(savedWord: SavedWordEntity): Long = 1L
        override suspend fun deleteById(id: Long) = Unit
        override suspend fun updateHighlightColor(id: Long, highlightColor: String) = Unit
        override suspend fun getMostRecentHighlightColor(): String? = null
        override suspend fun deleteByWordAndDictionary(word: String, dictionaryTitle: String) = Unit
        override fun observeIsWordSaved(word: String, dictionaryTitle: String): Flow<Boolean> = flowOf(false)
        override suspend fun isWordSavedOnce(word: String, dictionaryTitle: String): Boolean = false
        override fun observeAllSavedWords(): Flow<List<SavedWordEntity>> = flowOf(emptyList())
        override fun observeFilteredSavedWords(query: String): Flow<List<SavedWordEntity>> = flowOf(emptyList())
    }
}
