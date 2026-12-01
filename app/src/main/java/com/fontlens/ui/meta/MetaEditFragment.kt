package com.fontlens.ui.meta

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.fontlens.R
import com.fontlens.data.FontRepository
import com.fontlens.data.META_FIELDS
import com.fontlens.data.fieldValue
import com.fontlens.databinding.FragmentMetaEditBinding
import com.fontlens.databinding.ItemEditFieldBinding
import com.fontlens.utils.EditResult
import com.fontlens.utils.FontMetadataEditor
import com.fontlens.utils.TypefaceLoader
import kotlinx.coroutines.launch

class MetaEditFragment : Fragment() {

    private var _binding: FragmentMetaEditBinding? = null
    private val binding get() = _binding!!
    private val fields = ArrayList<Pair<String, ItemEditFieldBinding>>()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentMetaEditBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val id = requireArguments().getString("fontId")
        val font = id?.let { FontRepository.getById(it) } ?: run { findNavController().popBackStack(); return }
        val original = font.meta

        binding.toolbar.setNavigationOnClickListener { findNavController().popBackStack() }

        fields.clear()
        val inflater = LayoutInflater.from(requireContext())
        for ((key, _) in META_FIELDS) {
            val row = ItemEditFieldBinding.inflate(inflater, binding.formContainer, false)
            val value = original.fieldValue(key)
            row.tvFieldLabel.text = metaLabel(requireContext(), key)
            row.etFieldValue.setText(value)
            row.etFieldValue.hint = value.ifEmpty { "—" }
            binding.formContainer.addView(row.root)
            fields.add(key to row)
        }

        binding.btnSave.setOnClickListener {
            val updates = HashMap<String, String>()
            for ((key, row) in fields) {
                val text = row.etFieldValue.text?.toString().orEmpty()
                if (text != original.fieldValue(key)) updates[key] = text
            }
            if (updates.isEmpty()) { findNavController().popBackStack(); return@setOnClickListener }

            binding.btnSave.isEnabled = false
            val ctx = requireContext().applicationContext
            val appScope = viewLifecycleOwner.lifecycleScope
            appScope.launch {
                val result = FontMetadataEditor.write(ctx, font.uri, updates, FontRepository.settings.langCoverageThreshold)
                when (result) {
                    is EditResult.Success -> {
                        TypefaceLoader.invalidate(font.id)
                        FontRepository.updateFontMeta(font.id, result.meta)
                        Toast.makeText(ctx, R.string.meta_saved, Toast.LENGTH_SHORT).show()
                        if (_binding != null) findNavController().popBackStack()
                    }
                    is EditResult.Failure -> {
                        Toast.makeText(ctx, ctx.getString(R.string.meta_save_failed, result.reason), Toast.LENGTH_LONG).show()
                        _binding?.btnSave?.isEnabled = true
                    }
                }
            }
        }
    }

    override fun onDestroyView() { fields.clear(); _binding = null; super.onDestroyView() }
}
