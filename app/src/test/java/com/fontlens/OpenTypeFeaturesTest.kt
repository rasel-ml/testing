package com.fontlens

import com.fontlens.utils.BytesSource
import com.fontlens.utils.FeatureCategory
import com.fontlens.utils.OpenTypeFeatures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenTypeFeaturesTest {

    private fun u16s(vararg v: Int) = SyntheticFont.bytes { v.forEach { writeShort(it) } }

    /** GSUB with `liga` (f + i -> glyph 30, an unencoded glyph) and `smcp` (a -> 101, b -> 102). */
    private fun gsub(): ByteArray {
        val ligSub = u16s(1, 8, 1, 14) + u16s(1, 1, 6) + u16s(1, 4) + u16s(30, 2, 9)
        val lookup0 = u16s(4, 0, 1, 8) + ligSub
        val singleSub = u16s(1, 6, 100) + u16s(1, 2, 1, 2)
        val lookup1 = u16s(1, 0, 1, 8) + singleSub
        val lookupList = u16s(2, 6, 6 + lookup0.size) + lookup0 + lookup1
        val featureList = u16s(2) + "liga".toByteArray() + u16s(14) + "smcp".toByteArray() + u16s(20) +
            u16s(0, 1, 0) + u16s(0, 1, 1)
        val scriptList = u16s(0)
        val header = SyntheticFont.bytes { writeInt(0x00010000); writeShort(10); writeShort(12); writeShort(12 + featureList.size) }
        return header + scriptList + featureList + lookupList
    }

    private fun font() = SyntheticFont.build(ranges = listOf(0x61..0x7A, 0x300..0x302), gsub = gsub(), glyphCount = 60)

    @Test fun staticFontHasNothing() {
        val f = OpenTypeFeatures.parse(BytesSource(SyntheticFont.build()))
        assertNotNull(f)
        assertTrue(f!!.categories.isEmpty())
        assertTrue(f.gsubTags.isEmpty())
    }

    @Test fun readsLigaturesAndSmallCaps() {
        val f = OpenTypeFeatures.parse(BytesSource(font()))!!
        assertEquals(listOf("liga", "smcp"), f.gsubTags)
        val lig = f.categories.getValue(FeatureCategory.LIGATURES)
        assertEquals(1, lig.total)
        assertEquals("fi", lig.entries.single().input)          // glyph 6 = f, 9 = i via the cmap
        val sc = f.categories.getValue(FeatureCategory.SMALL_CAPS)
        assertEquals(2, sc.total)
        assertEquals(listOf("a", "b"), sc.entries.map { it.input })
    }

    @Test fun countsCombiningMarksAndUnencodedGlyphs() {
        val f = OpenTypeFeatures.parse(BytesSource(font()))!!
        assertEquals(listOf(0x300, 0x301, 0x302), f.combiningMarks)
        // The synthetic cmap numbers every range from glyph 1, so the 3 marks share ids with a–c:
        // 60 glyphs - .notdef - 26 distinct mapped glyphs
        assertEquals(33, f.unencodedGlyphs)
    }
}
