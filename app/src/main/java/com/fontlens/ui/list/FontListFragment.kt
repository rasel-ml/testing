package com.fontlens.ui.list

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.os.bundleOf
import androidx.core.widget.addTextChangedListener
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.fontlens.MainActivity
import com.fontlens.R
import com.fontlens.data.FontRepository
import com.fontlens.data.SortOrder
import com.fontlens.data.ThemeMode
import com.fontlens.databinding.BottomSheetSortBinding
import com.fontlens.databinding.FragmentFontListBinding
import com.fontlens.ui.DeleteFontDialog
import com.fontlens.utils.FolderScanner
import com.fontlens.utils.StorageDeleteHelper
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.launch

/**
 * One screen for both the Library and the Favorites tab. The nav graph passes `favorites=true` for the
 * Favorites destination; everything else is identical.
 */
class FontListFragment : Fragment() {

    private var _binding: FragmentFontListBinding? = null
    private val binding get() = _binding!!
    private val vm: FontListViewModel by viewModels()
    private var adapter: FontListAdapter? = null

    private val favoritesMode get() = arguments?.getBoolean(ARG_FAVORITES, false) ?: false

    // Must be created before the fragment starts (registers an activity-result launcher).
    private val deleter = StorageDeleteHelper(this) { deleted, requested -> onDeleteResult(deleted, requested) }

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) onFolderPicked(uri)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentFontListBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        vm.setFavoritesOnly(favoritesMode)

        setupChrome()

        val a = FontListAdapter(
            scope = viewLifecycleOwner.lifecycleScope,
            onSampleClick = { font, text -> openPreview(font.id, text) },
            onFavoriteClick = { font -> FontRepository.toggleFavorite(font.id) },
            onRemoveClick = { font ->
                DeleteFontDialog.show(
                    requireContext(), font,
                    onRemoveFromLibrary = { FontRepository.hideFromLibrary(setOf(font.id)) },
                    onDeletePermanently = { deleter.delete(listOf(font.uri)) }
                )
            },
            onToggleSelect = vm::toggleSelected,
            onLongPress = vm::startSelection
        )
        adapter = a
        binding.rvFonts.layoutManager = LinearLayoutManager(requireContext())
        binding.rvFonts.adapter = a
        binding.rvFonts.setHasFixedSize(false)
        (binding.rvFonts.itemAnimator as? androidx.recyclerview.widget.SimpleItemAnimator)?.supportsChangeAnimations = false

        val backCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() { vm.clearSelection() }
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback)

        binding.etSearch.setText(vm.query.value)
        binding.etSearch.addTextChangedListener { vm.query.value = it?.toString().orEmpty() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.state.collect { s ->
                        a.submitList(s.items)
                        binding.tvCount.text = s.shown.toString()
                        val empty = s.loaded && s.items.isEmpty()
                        binding.layoutEmpty.visibility = if (empty) View.VISIBLE else View.GONE
                        binding.rvFonts.visibility = if (empty) View.GONE else View.VISIBLE
                        binding.tvEmpty.text = when {
                            vm.query.value.isNotBlank() -> getString(R.string.no_results)
                            favoritesMode -> getString(R.string.no_favorites)
                            else -> getString(R.string.no_fonts)
                        }
                        renderSelectionBar(vm.selection.value, s.total)
                    }
                }
                launch { FontRepository.favorites.collect { a.setFavorites(it) } }
                launch {
                    vm.selection.collect { sel ->
                        a.setSelection(sel)
                        backCallback.isEnabled = sel.isNotEmpty()
                        renderSelectionBar(sel, vm.state.value.total)
                    }
                }
                launch { FolderScanner.state.collect { renderScan(it) } }
                if (!favoritesMode) launch { FolderScanner.events.collect { onScanEvent(it) } }
            }
        }
    }

    // ── chrome (toolbar / buttons) ───────────────────────────────────────────

    private fun setupChrome() {
        binding.tvTitle.setText(if (favoritesMode) R.string.favorites else R.string.library)
        if (favoritesMode) {
            binding.fabAdd.visibility = View.GONE
            binding.btnHamburger.visibility = View.GONE
            binding.btnSort.visibility = View.GONE
            binding.btnTheme.visibility = View.GONE
            binding.ivEmptyIcon.setImageResource(R.drawable.ic_star_sad)
            binding.ivEmptyIcon.isClickable = false
            binding.btnSelFavorite.contentDescription = getString(R.string.cd_remove_from_favorites)
        } else {
            binding.btnHamburger.setOnClickListener { (activity as? MainActivity)?.openDrawer() }
            binding.fabAdd.setOnClickListener { pickFolder.launch(null) }
            binding.ivEmptyIcon.setOnClickListener { pickFolder.launch(null) }
            binding.btnSort.setOnClickListener { showSortSheet() }
            applyThemeButton()
            binding.btnTheme.setOnClickListener {
                val next = if (FontRepository.settings.themeMode == ThemeMode.NIGHT) ThemeMode.DAY else ThemeMode.NIGHT
                FontRepository.updateSettings { it.copy(themeMode = next) }
                requireActivity().recreate()
            }
        }

        binding.btnCancelSelection.setOnClickListener { vm.clearSelection() }
        binding.btnSelectAll.setOnClickListener { vm.selectAllShown() }
        binding.btnSelFavorite.setOnClickListener {
            val ids = vm.selection.value
            if (ids.isEmpty()) return@setOnClickListener
            FontRepository.setFavorite(ids, !favoritesMode)
            toast(resources.getQuantityString(if (favoritesMode) R.plurals.toast_removed_favorites else R.plurals.toast_added_favorites, ids.size, ids.size))
            vm.clearSelection()
        }
        binding.btnSelDelete.setOnClickListener { confirmDeleteSelection() }
    }

    private fun applyThemeButton() {
        val mode = FontRepository.settings.themeMode
        binding.btnTheme.visibility = if (mode == ThemeMode.SYSTEM) View.GONE else View.VISIBLE
        binding.btnTheme.setImageResource(if (mode == ThemeMode.NIGHT) R.drawable.ic_moon else R.drawable.ic_sun)
    }

    private fun renderSelectionBar(sel: Set<String>, total: Int) {
        val selecting = sel.isNotEmpty()
        binding.toolbarNormal.visibility = if (selecting) View.GONE else View.VISIBLE
        binding.toolbarSelection.visibility = if (selecting) View.VISIBLE else View.GONE
        binding.searchLayout.visibility = if (selecting) View.GONE else View.VISIBLE
        if (selecting) binding.tvSelectedCount.text = getString(R.string.selected_count, sel.size, total)
    }

    private fun renderScan(s: FolderScanner.State) {
        binding.layoutScan.visibility = if (s.active) View.VISIBLE else View.GONE
        if (!s.active) return
        binding.progressScan.isIndeterminate = s.total <= 0
        binding.progressScan.max = s.total.coerceAtLeast(1)
        binding.progressScan.progress = s.done
        binding.tvScanStatus.text = getString(R.string.scan_progress, s.done, s.total, s.folder)
    }

    private fun onScanEvent(e: FolderScanner.Event) {
        when (e) {
            is FolderScanner.Event.Loaded -> toast(
                if (e.found == 0) getString(R.string.scan_none, e.folder)
                else resources.getQuantityString(R.plurals.scan_done, e.added, e.added, e.found, e.folder))
            is FolderScanner.Event.Unreadable -> toast(getString(R.string.scan_unreadable, e.folder))
        }
    }

    // ── actions ──────────────────────────────────────────────────────────────

    private fun openPreview(fontId: String, sample: String) {
        findNavController().navigate(R.id.previewFragment, bundleOf(
            "fontId" to fontId, "tempMode" to false, "initialSampleText" to sample))
    }

    private fun onFolderPicked(uri: Uri) {
        val resolver = requireContext().contentResolver
        val rw = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val persisted = try { resolver.takePersistableUriPermission(uri, rw); true } catch (_: Exception) {
            try { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); true }
            catch (_: Exception) { false }
        }
        if (!persisted) { toast(getString(R.string.folder_permission_failed)); return }
        FontRepository.saveFolderUri(uri)
        FolderScanner.scanFolder(requireContext(), uri)
    }

    private fun confirmDeleteSelection() {
        val ids = vm.selection.value
        if (ids.isEmpty()) return
        val ctx = requireContext()
        AlertDialog.Builder(ctx)
            .setTitle(resources.getQuantityString(R.plurals.delete_n_title, ids.size, ids.size))
            .setMessage(R.string.delete_n_message)
            .setPositiveButton(R.string.delete_from_storage) { _, _ ->
                AlertDialog.Builder(ctx)
                    .setTitle(resources.getQuantityString(R.plurals.perm_delete_n_title, ids.size, ids.size))
                    .setMessage(R.string.cannot_be_undone)
                    .setPositiveButton(R.string.delete) { _, _ ->
                        val uris = ids.mapNotNull { FontRepository.getById(it)?.uri }
                        vm.clearSelection()
                        deleter.delete(uris)     // library is updated only for files really deleted
                    }
                    .setNegativeButton(R.string.cancel, null).show()
            }
            .setNeutralButton(R.string.remove_from_library) { _, _ ->
                FontRepository.hideFromLibrary(ids)
                vm.clearSelection()
                toast(resources.getQuantityString(R.plurals.toast_removed, ids.size, ids.size))
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun onDeleteResult(deleted: List<Uri>, requested: Int) {
        if (deleted.isNotEmpty()) FontRepository.removeByUris(deleted)
        if (_binding == null && context == null) return
        val ctx = context ?: return
        Toast.makeText(ctx, when {
            deleted.size == requested -> ctx.resources.getQuantityString(R.plurals.toast_deleted_all, deleted.size, deleted.size)
            deleted.isEmpty() -> ctx.getString(R.string.toast_delete_failed)
            else -> ctx.resources.getQuantityString(R.plurals.toast_deleted_some, requested, deleted.size, requested)
        }, Toast.LENGTH_SHORT).show()
    }

    private fun showSortSheet() {
        val dialog = BottomSheetDialog(requireContext(), R.style.Theme_FontLens_BottomSheet)
        val sb = BottomSheetSortBinding.inflate(LayoutInflater.from(requireContext()))
        dialog.setContentView(sb.root)
        when (vm.sort.value) {
            SortOrder.NAME_ASC -> sb.rbNameAsc
            SortOrder.NAME_DESC -> sb.rbNameDesc
            SortOrder.DATE_ASC -> sb.rbDateAsc
            SortOrder.DATE_DESC -> sb.rbDateDesc
            SortOrder.FOLDER -> sb.rbFolder
        }.isChecked = true
        sb.rgSort.setOnCheckedChangeListener { _, id ->
            vm.sort.value = when (id) {
                R.id.rb_name_desc -> SortOrder.NAME_DESC
                R.id.rb_date_asc -> SortOrder.DATE_ASC
                R.id.rb_date_desc -> SortOrder.DATE_DESC
                R.id.rb_folder -> SortOrder.FOLDER
                else -> SortOrder.NAME_ASC
            }
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun toast(msg: String) { context?.let { Toast.makeText(it, msg, Toast.LENGTH_SHORT).show() } }

    override fun onResume() {
        super.onResume()
        if (_binding != null && !favoritesMode) applyThemeButton()   // may have changed in Settings
    }

    override fun onDestroyView() {
        binding.rvFonts.adapter = null
        adapter = null
        _binding = null
        super.onDestroyView()
    }

    companion object { const val ARG_FAVORITES = "favorites" }
}
