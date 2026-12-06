package com.fontlens.ui.meta

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.fontlens.R
import com.fontlens.data.FontRepository
import com.fontlens.data.META_FIELDS
import com.fontlens.data.fieldValue
import com.fontlens.databinding.FragmentMetadataBinding
import kotlinx.coroutines.launch

/** Read-only metadata list (shared by the library and by fonts opened from other apps). */
class MetaFragment : Fragment() {

    private var _binding: FragmentMetadataBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentMetadataBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val id = requireArguments().getString("fontId")
        if (id == null || FontRepository.getById(id) == null) { findNavController().popBackStack(); return }

        binding.toolbar.setNavigationOnClickListener { findNavController().popBackStack() }
        binding.rvMeta.layoutManager = LinearLayoutManager(requireContext())
        binding.btnEdit.setOnClickListener { findNavController().navigate(R.id.metaEditFragment, bundleOf("fontId" to id)) }

        // Re-render whenever the font changes (e.g. after saving edits).
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                FontRepository.fonts.collect { render(id) }
            }
        }
    }

    private fun render(id: String) {
        val font = FontRepository.getById(id) ?: return
        // Library fonts are editable; fonts opened from other apps only when the app really holds write access to the URI.
        val editable = FontRepository.isInLibrary(id) || com.fontlens.utils.UriAccess.canWrite(requireContext(), font.uri)
        binding.btnEdit.visibility = if (editable) View.VISIBLE else View.GONE
        val fileBase = com.fontlens.utils.FontFileRenamer.fileName(requireContext(), font.uri)
            ?.let { com.fontlens.utils.FileNames.split(it).first }
        val rows = ArrayList<Pair<String, String>>()
        if (fileBase != null) rows.add(getString(R.string.meta_file_name) to fileBase)
        META_FIELDS.forEach { (key, _) ->
            val v = font.meta.fieldValue(key)
            if (v.isNotBlank()) rows.add(metaLabel(requireContext(), key) to v)
        }
        binding.tvEmpty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        binding.rvMeta.visibility = if (rows.isEmpty()) View.GONE else View.VISIBLE
        binding.rvMeta.adapter = MetaAdapter(rows)
    }

    override fun onDestroyView() { _binding = null; super.onDestroyView() }
}
