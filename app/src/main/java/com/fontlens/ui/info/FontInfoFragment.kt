package com.fontlens.ui.info

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.fontlens.R
import com.fontlens.data.FontRepository
import com.fontlens.databinding.FragmentFontInfoBinding
import com.fontlens.databinding.ItemInfoRowBinding

class FontInfoFragment : Fragment() {

    private var _binding: FragmentFontInfoBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentFontInfoBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val font = requireArguments().getString("fontId")?.let { FontRepository.getById(it) }
            ?: run { findNavController().popBackStack(); return }
        val m = font.meta
        binding.toolbar.setNavigationOnClickListener { findNavController().popBackStack() }

        fun bool(row: ItemInfoRowBinding, label: Int, value: Boolean) {
            row.tvInfoKey.setText(label)
            row.tvInfoValue.setText(if (value) R.string.yes else R.string.no_str)
            row.tvInfoValue.setTextColor(ContextCompat.getColor(requireContext(), if (value) R.color.success else R.color.error_red))
        }
        fun text(row: ItemInfoRowBinding, label: Int, value: String) {
            row.tvInfoKey.setText(label); row.tvInfoValue.text = value
        }

        bool(binding.rowBold, R.string.bold_support, m.boldSupport)
        bool(binding.rowItalic, R.string.italic_support, m.italicSupport)
        bool(binding.rowCondensed, R.string.condensed_support, m.condensedSupport)
        bool(binding.rowExtended, R.string.extended_support, m.extendedSupport)
        bool(binding.rowMono, R.string.monospaced, m.isFixedPitch)
        text(binding.rowGlyphs, R.string.num_glyphs, "%,d".format(m.numGlyphs))
        text(binding.rowWeight, R.string.weight_class, if (m.weightName.isEmpty()) "${m.weight}" else "${m.weight} (${m.weightName})")
        text(binding.rowUpm, R.string.units_per_em, m.unitsPerEm.toString())
        text(binding.rowItalicAngle, R.string.italic_angle, "%.2f°".format(m.italicAngle))
        text(binding.rowChars, R.string.supported_chars, "%,d".format(m.coverage.size))
        text(binding.rowTables, R.string.font_tables, m.tables.joinToString(", "))
    }

    override fun onDestroyView() { _binding = null; super.onDestroyView() }
}
