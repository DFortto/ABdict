// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.tts

import androidx.lifecycle.viewModelScope
import io.github.dfortto.abdict.data.local.dao.DictionaryDao
import io.github.dfortto.abdict.data.local.dao.SavedWordDao
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.data.local.entity.DictionaryEntryEntity
import io.github.dfortto.abdict.data.local.entity.SavedWordEntity
import io.github.dfortto.abdict.data.local.model.DictionarySearchResult
import io.github.dfortto.abdict.data.repository.DictionaryRepository
import io.github.dfortto.abdict.domain.parser.DictionaryParserRegistry
import io.github.dfortto.abdict.ui.DictionaryViewModel
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TtsVoiceSelectionTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val createdViewModels = mutableListOf<DictionaryViewModel>()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        createdViewModels.forEach { it.viewModelScope.cancel() }
        createdViewModels.clear()
        Dispatchers.resetMain()
    }

    private class InMemoryTtsVoicePreferences : TtsVoicePreferences {
        private val map = LinkedHashMap<Long, String>()

        override fun getVoiceName(dictionaryId: Long): String? = map[dictionaryId]

        override fun setVoiceName(dictionaryId: Long, voiceName: String?) {
            val cleaned = voiceName?.trim()?.takeIf { it.isNotEmpty() }
            if (cleaned == null) {
                map.remove(dictionaryId)
            } else {
                map[dictionaryId] = cleaned
            }
        }

        override fun clearVoiceForDictionary(dictionaryId: Long) {
            map.remove(dictionaryId)
        }

        override fun getAllSavedVoices(): Map<Long, String> = map.toMap()
    }

    private class FakeMultiVoiceController(
        private val defaultVoiceLocale: Locale?,
        private val installedVoiceNames: Set<String>,
        private val supportedLanguages: Set<String> = setOf("en", "de", "pt", "es")
    ) : TtsVoiceController {
        var activeVoiceName: String? = null
        var activeLocale: Locale? = defaultVoiceLocale
        var usedDefaultVoice: Boolean = defaultVoiceLocale != null
        val appliedEvents = mutableListOf<String>()

        override fun getDefaultVoiceLocale(): Locale? = defaultVoiceLocale

        override fun applyDefaultVoice(): Boolean {
            if (defaultVoiceLocale == null) return false
            activeVoiceName = null
            activeLocale = defaultVoiceLocale
            usedDefaultVoice = true
            appliedEvents.add("defaultVoice:${defaultVoiceLocale.toLanguageTag()}")
            return true
        }

        override fun applyVoiceByName(voiceName: String): Boolean {
            if (voiceName !in installedVoiceNames) return false
            activeVoiceName = voiceName
            usedDefaultVoice = false
            appliedEvents.add("customVoice:$voiceName")
            return true
        }

        override fun isLanguageAvailable(locale: Locale): Boolean {
            return locale.language.lowercase(Locale.ROOT) in supportedLanguages
        }

        override fun applyLocale(locale: Locale): Boolean {
            if (!isLanguageAvailable(locale)) return false
            activeVoiceName = null
            activeLocale = locale
            usedDefaultVoice = false
            appliedEvents.add("locale:${locale.toLanguageTag()}")
            return true
        }
    }

    @Test
    fun appliesCustomVoiceBoundToDictionaryAndRestoresDefaultForOtherDictionary() {
        val enGb = Locale.UK
        val customUsVoice = "en-us-x-tpf-local"
        val customDeVoice = "de-de-x-deb-local"
        val controller = FakeMultiVoiceController(
            defaultVoiceLocale = enGb,
            installedVoiceNames = setOf(customUsVoice, customDeVoice)
        )

        // 1. Dicionário 1 tem voz customizada vinculada -> aplica exatamente essa voz
        val dict1Outcome = AndroidTtsManager.applyResolvedTarget(
            controller = controller,
            languageHint = "en",
            preferredVoiceName = customUsVoice,
            systemLocale = enGb,
            wasOverridden = false
        )
        assertTrue(dict1Outcome.success)
        assertTrue(dict1Outcome.overriddenDefaultVoice)
        assertEquals(TtsTarget.UseCustomVoice(customUsVoice), dict1Outcome.target)
        assertEquals(customUsVoice, controller.activeVoiceName)

        // 2. Dicionário 2 está em System default (preferredVoiceName = null) -> restaura en-GB sem vazar voz anterior
        val dict2Outcome = AndroidTtsManager.applyResolvedTarget(
            controller = controller,
            languageHint = "eng",
            preferredVoiceName = null,
            systemLocale = enGb,
            wasOverridden = dict1Outcome.overriddenDefaultVoice
        )
        assertTrue(dict2Outcome.success)
        assertFalse(dict2Outcome.overriddenDefaultVoice)
        assertEquals(TtsTarget.UseDefaultVoice, dict2Outcome.target)
        assertNull(controller.activeVoiceName)
        assertTrue(controller.usedDefaultVoice)
        assertEquals(Locale.UK, controller.activeLocale)

        // 3. Dicionário 3 tem sua própria voz customizada (alemão) -> aplica sem interferência
        val dict3Outcome = AndroidTtsManager.applyResolvedTarget(
            controller = controller,
            languageHint = "deu",
            preferredVoiceName = customDeVoice,
            systemLocale = enGb,
            wasOverridden = dict2Outcome.overriddenDefaultVoice
        )
        assertTrue(dict3Outcome.success)
        assertEquals(TtsTarget.UseCustomVoice(customDeVoice), dict3Outcome.target)
        assertEquals(customDeVoice, controller.activeVoiceName)
        assertEquals(
            listOf("customVoice:$customUsVoice", "defaultVoice:en-GB", "customVoice:$customDeVoice"),
            controller.appliedEvents
        )
    }

    @Test
    fun fallsBackToAutomaticResolutionWhenSavedCustomVoiceWasRemovedFromDevice() {
        val enGb = Locale.UK
        val removedVoice = "en-gb-x-removed-local"
        val controller = FakeMultiVoiceController(
            defaultVoiceLocale = enGb,
            installedVoiceNames = setOf("en-gb-x-gba-local")
        )

        val outcome = AndroidTtsManager.applyResolvedTarget(
            controller = controller,
            languageHint = "eng",
            preferredVoiceName = removedVoice,
            systemLocale = enGb,
            wasOverridden = false
        )
        assertTrue(outcome.success)
        assertEquals(TtsTarget.UseDefaultVoice, outcome.target)
        assertTrue(controller.usedDefaultVoice)
        assertEquals(Locale.UK, controller.activeLocale)
        assertEquals(listOf("defaultVoice:en-GB"), controller.appliedEvents)
    }

    @Test
    fun filtersNotInstalledVoicesAndOrdersMatchingOfflineVoicesFirst() {
        val rawVoices = listOf(
            RawTtsVoice(
                name = "en-gb-x-missing-local",
                locale = Locale.UK,
                isNetworkConnectionRequired = false,
                features = setOf(TtsVoiceCatalogBuilder.FEATURE_NOT_INSTALLED)
            ),
            RawTtsVoice(
                name = "en-gb-x-fis-network",
                locale = Locale.UK,
                isNetworkConnectionRequired = true
            ),
            RawTtsVoice(
                name = "en-gb-x-gba-local",
                locale = Locale.UK,
                isNetworkConnectionRequired = false
            ),
            RawTtsVoice(
                name = "en-gb-x-rjs-local",
                locale = Locale.UK,
                isNetworkConnectionRequired = false
            ),
            RawTtsVoice(
                name = "de-de-x-deb-local",
                locale = Locale.GERMANY,
                isNetworkConnectionRequired = false
            ),
            RawTtsVoice(
                name = "de-de-x-deg-network",
                locale = Locale.GERMANY,
                isNetworkConnectionRequired = true
            )
        )

        val options = TtsVoiceCatalogBuilder.buildVoiceOptions(rawVoices, displayLocale = Locale.ENGLISH)

        // Voz com KEY_FEATURE_NOT_INSTALLED deve ser excluída
        assertFalse(options.any { it.voiceName == "en-gb-x-missing-local" })
        assertEquals(5, options.size)

        // Múltiplas vozes para English (United Kingdom) recebem índice e sufixo diferenciadores
        val ukVoices = options.filter { it.locale == Locale.UK }
        assertEquals(3, ukVoices.size)
        assertEquals(listOf(1, 2, 3), ukVoices.map { it.duplicateGroupIndex })
        assertEquals(listOf(true, true, false), ukVoices.map { it.isOffline })
        assertEquals("gba", ukVoices[0].variantCode)
        assertEquals("rjs", ukVoices[1].variantCode)
        assertEquals("fis", ukVoices[2].variantCode)

        // Particionamento para dicionário em inglês coloca vozes 'en' primeiro (offline antes de online)
        val partitioned = TtsVoiceCatalogBuilder.partitionForDictionary(
            allVoices = options,
            dictionarySourceLanguage = "eng"
        )
        assertEquals(3, partitioned.matchingVoices.size)
        assertTrue(partitioned.matchingVoices.all { it.baseLanguage == "en" })
        assertEquals(listOf(true, true, false), partitioned.matchingVoices.map { it.isOffline })

        assertEquals(2, partitioned.otherVoices.size)
        assertTrue(partitioned.otherVoices.all { it.baseLanguage == "de" })
        assertEquals(listOf(true, false), partitioned.otherVoices.map { it.isOffline })
    }

    @Test
    fun deletingDictionaryClearsSavedVoicePreference() {
        val voicePrefs = InMemoryTtsVoicePreferences()
        voicePrefs.setVoiceName(10L, "en-gb-x-gba-local")
        voicePrefs.setVoiceName(20L, "de-de-x-deb-local")

        val vm = DictionaryViewModel(
            repository = createStubRepository(),
            uiPrefs = null,
            ttsVoicePreferences = voicePrefs
        ).also(createdViewModels::add)

        assertEquals("en-gb-x-gba-local", vm.getSavedVoiceName(10L))
        assertEquals("de-de-x-deb-local", vm.getSavedVoiceName(20L))

        // Selecionar System default (null) remove apenas o vínculo daquele dicionário
        vm.onSelectDictionaryVoice(20L, null)
        assertNull(vm.getSavedVoiceName(20L))
        assertNull(voicePrefs.getVoiceName(20L))

        // Reatribui e depois exclui o dicionário 10 -> preferência deve ser removida
        vm.onSelectDictionaryVoice(20L, "de-de-x-deb-local")
        vm.onDeleteDictionary(10L)

        assertNull(voicePrefs.getVoiceName(10L))
        assertNull(vm.getSavedVoiceName(10L))
        assertFalse(vm.dictionaryVoiceNames.value.containsKey(10L))
        assertEquals("de-de-x-deb-local", vm.getSavedVoiceName(20L))
    }

    private fun createStubRepository(): DictionaryRepository = DictionaryRepository(
        database = null,
        dao = NoOpDictionaryDao(),
        savedWordDao = NoOpSavedWordDao(),
        parserRegistry = DictionaryParserRegistry()
    )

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
