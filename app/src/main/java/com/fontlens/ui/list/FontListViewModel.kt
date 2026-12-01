package com.fontlens.ui.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fontlens.data.FontItem
import com.fontlens.data.FontListItem
import com.fontlens.data.FontRepository
import com.fontlens.data.SortOrder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers

/** Shared by the Library and Favorites screens (same fragment, different [setFavoritesOnly]). */
class FontListViewModel : ViewModel() {

    data class UiState(
        val items: List<FontListItem> = emptyList(),
        val shown: Int = 0,
        val total: Int = 0,
        val loaded: Boolean = false
    )

    private val favoritesOnly = MutableStateFlow(false)
    val query = MutableStateFlow("")
    val sort = MutableStateFlow(SortOrder.NAME_ASC)
    val selection = MutableStateFlow<Set<String>>(emptySet())

    fun setFavoritesOnly(value: Boolean) { favoritesOnly.value = value }

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val state: StateFlow<UiState> = combine(
        FontRepository.fonts,
        FontRepository.favorites,
        favoritesOnly,
        query.debounce { if (it.isEmpty()) 0L else 150L },
        sort
    ) { fonts, favs, onlyFavs, q, order -> build(fonts, favs, onlyFavs, q, order) }
        .flowOn(Dispatchers.Default)
        .combine(FontRepository.ready) { s, ready -> s.copy(loaded = ready) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    private fun build(
        fonts: List<FontItem>, favs: Set<String>, onlyFavs: Boolean, q: String, order: SortOrder
    ): UiState {
        val base = if (onlyFavs) fonts.filter { it.id in favs } else fonts
        val needle = q.trim()
        val filtered = if (needle.isEmpty()) base else base.filter {
            it.displayName.contains(needle, true) || it.meta.family.contains(needle, true) ||
                it.meta.fullName.contains(needle, true)
        }
        val sorted = when (order) {
            SortOrder.NAME_ASC  -> filtered.sortedBy { it.sortKey }
            SortOrder.NAME_DESC -> filtered.sortedByDescending { it.sortKey }
            SortOrder.DATE_ASC  -> filtered.sortedBy { it.addedAt }
            SortOrder.DATE_DESC -> filtered.sortedByDescending { it.addedAt }
            SortOrder.FOLDER    -> filtered.sortedWith(compareBy({ it.folderPath }, { it.sortKey }))
        }
        val items: List<FontListItem> = if (order != SortOrder.FOLDER) {
            sorted.map { FontListItem.Font(it) }
        } else {
            val out = ArrayList<FontListItem>(sorted.size + 8)
            var last: String? = null
            for (f in sorted) {
                if (f.folderPath != last) { out.add(FontListItem.FolderHeader(f.folderPath)); last = f.folderPath }
                out.add(FontListItem.Font(f))
            }
            out
        }
        return UiState(items, filtered.size, base.size)
    }

    // ── selection ────────────────────────────────────────────────────────────

    fun toggleSelected(id: String) { selection.value = selection.value.let { if (id in it) it - id else it + id } }
    fun startSelection(id: String) { if (selection.value.isEmpty()) selection.value = setOf(id) }
    fun clearSelection() { selection.value = emptySet() }
    fun selectAllShown() {
        selection.value = state.value.items.mapNotNullTo(HashSet()) { (it as? FontListItem.Font)?.font?.id }
    }
}
