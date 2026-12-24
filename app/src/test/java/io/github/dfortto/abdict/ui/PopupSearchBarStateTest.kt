// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui

import androidx.lifecycle.viewModelScope
import io.github.dfortto.abdict.data.local.dao.DictionaryDao
import io.github.dfortto.abdict.data.local.dao.SavedWordDao
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.data.local.entity.DictionaryEntryEntity
import io.github.dfortto.abdict.data.local.entity.SavedWordEntity
import io.github.dfortto.abdict.data.local.model.DictionarySearchResult
import io.github.dfortto.abdict.data.repository.DictionaryRepository
import io.github.dfortto.abdict.domain.parser.DictionaryParserRegistry
import io.github.dfortto.abdict.ui.popup.nextSearchBarVisibilityOnClearClick
import io.github.dfortto.abdict.ui.popup.nextSearchBarVisibilityOnSearchTabClick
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PopupSearchBarStateTest {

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

    private fun createViewModel(): DictionaryViewModel {
        return DictionaryViewModel(repository = createStubRepository(), uiPrefs = null)
            .also(createdViewModels::add)
    }

    @Test
    fun `tapping search icon on main tab toggles visibility`() {
        // Estado inicial recolhido (false) -> primeiro toque abre (true)
        assertTrue(
            nextSearchBarVisibilityOnSearchTabClick(
                activeSection = PopupSection.SEARCH,
                currentVisible = false,
                hasActiveQuery = true
            )
        )
        // Aberta (true) -> segundo toque recolhe (false)
        assertFalse(
            nextSearchBarVisibilityOnSearchTabClick(
                activeSection = PopupSection.SEARCH,
                currentVisible = true,
                hasActiveQuery = true
            )
        )
        // Mesmo sem palavra buscada, alterna normalmente quando já está na aba principal
        assertTrue(
            nextSearchBarVisibilityOnSearchTabClick(
                activeSection = PopupSection.SEARCH,
                currentVisible = false,
                hasActiveQuery = false
            )
        )
        assertFalse(
            nextSearchBarVisibilityOnSearchTabClick(
                activeSection = PopupSection.SEARCH,
                currentVisible = true,
                hasActiveQuery = false
            )
        )
    }

    @Test
    fun `tapping search icon from other tabs keeps bar collapsed when a word is already loaded`() {
        assertFalse(
            nextSearchBarVisibilityOnSearchTabClick(
                activeSection = PopupSection.SAVED_WORDS,
                currentVisible = false,
                hasActiveQuery = true
            )
        )
        assertFalse(
            nextSearchBarVisibilityOnSearchTabClick(
                activeSection = PopupSection.DICTIONARIES,
                currentVisible = false,
                hasActiveQuery = true
            )
        )
    }

    @Test
    fun `tapping search icon from other tabs opens bar only when no word was searched yet`() {
        assertTrue(
            nextSearchBarVisibilityOnSearchTabClick(
                activeSection = PopupSection.SAVED_WORDS,
                currentVisible = false,
                hasActiveQuery = false
            )
        )
        assertTrue(
            nextSearchBarVisibilityOnSearchTabClick(
                activeSection = PopupSection.DICTIONARIES,
                currentVisible = false,
                hasActiveQuery = false
            )
        )
    }

    @Test
    fun `clear button keeps bar open when clearing text and collapses when already empty`() {
        assertTrue(nextSearchBarVisibilityOnClearClick("alexandria"))
        assertTrue(nextSearchBarVisibilityOnClearClick(" "))
        assertFalse(nextSearchBarVisibilityOnClearClick(""))
    }

    @Test
    fun `handleLaunchIntent always increments collapseSearchBarToken on process text and normal launch`() {
        val vm = createViewModel()
        assertEquals(0L, vm.collapseSearchBarToken.value)

        // 1. Abertura via ACTION_PROCESS_TEXT (leitor de e-book / navegador)
        vm.handleLaunchIntent(
            selectedProcessText = "civilization",
            isReadOnly = true,
            isProcessTextIntent = true
        )
        assertEquals(1L, vm.collapseSearchBarToken.value)
        assertEquals("civilization", vm.searchQuery.value)

        // 2. Abertura normal pelo ícone do launcher (também não deve forçar abertura da barra)
        vm.handleLaunchIntent(
            selectedProcessText = null,
            isReadOnly = true,
            isProcessTextIntent = false
        )
        assertEquals(2L, vm.collapseSearchBarToken.value)
        assertEquals(0L, vm.expandSearchBarToken.value)
        assertEquals("", vm.searchQuery.value)
    }

    @Test
    fun `handleSharedTextIntent collapses search bar on valid word and expands on empty or url only`() {
        val vm = createViewModel()

        // 1. Compartilhamento com palavra válida -> busca imediata com barra recolhida e sem onboarding
        vm.handleSharedTextIntent("resilience")
        assertEquals("resilience", vm.searchQuery.value)
        assertEquals(1L, vm.collapseSearchBarToken.value)
        assertEquals(0L, vm.expandSearchBarToken.value)
        assertFalse(vm.shouldShowOnboarding.value)
        assertTrue(vm.isReadOnlySelection.value)

        // 2. Compartilhamento vazio ou somente URL -> limpa query e expande barra de pesquisa
        vm.handleSharedTextIntent(null)
        assertEquals("", vm.searchQuery.value)
        assertEquals(1L, vm.expandSearchBarToken.value)
        assertFalse(vm.shouldShowOnboarding.value)

        // 3. Novo compartilhamento com termo válido (onNewIntent) -> recolhe barra novamente
        vm.handleSharedTextIntent("arrangement")
        assertEquals("arrangement", vm.searchQuery.value)
        assertEquals(2L, vm.collapseSearchBarToken.value)
        assertEquals(0L, vm.expandSearchBarToken.value)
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
