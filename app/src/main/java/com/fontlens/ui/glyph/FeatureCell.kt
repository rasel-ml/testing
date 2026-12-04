package com.fontlens.ui.glyph

import android.content.Context
import com.fontlens.R
import com.fontlens.utils.FeatureCategory
import com.fontlens.utils.FeatureEntry

/**
 * One box on a feature page. [text] is drawn with [settings] (OpenType feature string, e.g. "smcp=1") so the font's own
 * shaping produces the glyph; [subtitle] shows the input ("f + i"); [tag] is a tiny feature label.
 */
data class FeatureCell(val text: String, val subtitle: String, val tag: String?, val settings: String?) {
    companion object {
        fun from(e: FeatureEntry): FeatureCell {
            val inputs = e.input.codePoints().toArray().joinToString(" + ") { String(Character.toChars(it)) }
            val tag = if (e.altCount > 1) "${e.tag} #${e.alt}" else e.tag
            return FeatureCell(e.input, inputs, tag, "${e.tag}=${e.alt}")
        }

        /** Combining marks are shown on a dotted circle so they are visible on their own. */
        fun mark(cp: Int) = FeatureCell("\u25CC" + String(Character.toChars(cp)), "U+%04X".format(cp), null, null)
    }
}

fun FeatureCategory.titleRes(): Int = when (this) {
    FeatureCategory.LIGATURES -> R.string.feat_ligatures
    FeatureCategory.SMALL_CAPS -> R.string.feat_small_caps
    FeatureCategory.SWASH -> R.string.feat_swash
    FeatureCategory.STYLISTIC_ALTERNATES -> R.string.feat_salt
    FeatureCategory.STYLISTIC_SETS -> R.string.feat_stylistic_sets
    FeatureCategory.CHARACTER_VARIANTS -> R.string.feat_char_variants
    FeatureCategory.FIGURES -> R.string.feat_figures
    FeatureCategory.SCRIPTS_FRACTIONS -> R.string.feat_fractions
    FeatureCategory.OTHER_ALTERNATES -> R.string.feat_other_alternates
    FeatureCategory.CONTEXTUAL -> R.string.feat_contextual
}

fun FeatureCategory.title(ctx: Context): String = ctx.getString(titleRes())
