package com.fontlens.utils

import com.fontlens.data.AppSettings
import com.fontlens.data.ColorTheme
import com.fontlens.data.ThemeMode
import org.junit.Assert.*
import org.junit.Test

class BackupXmlTest {
    private val base = AppSettings()
    private fun ok(xml: String) = BackupXml.parse(xml.toByteArray(), base) as BackupXml.Parsed.Ok
    private fun bad(xml: String) = BackupXml.parse(xml.toByteArray(), base) as BackupXml.Parsed.Invalid

    @Test fun roundTripKeepsEverything() {
        val s = base.copy(
            glyphShowAll = true, glyphShowEmpty = true, hideFavoritesFromLibrary = true, folderRecursive = false,
            colorTheme = ColorTheme.BLUE, themeMode = ThemeMode.NIGHT, preferMetaSample = true, langCoverageThreshold = 75,
            dedicatedExternalSample = true, dedicatedExternalSampleText = "Line 1 <&> \"q\"\nLine 2 😀",
            langSamplesByIso = base.langSamplesByIso + ("en" to "Hello\nWorld & <co>"), dividerPosition = 3
        )
        val r = ok(BackupXml.write(s, listOf("b_2", "a_1", "a_1")))
        assertEquals(s, r.backup.settings)
        assertEquals(setOf("a_1", "b_2"), r.backup.favorites)
    }
    @Test fun defaultThresholdIs60() = assertEquals(60, AppSettings().langCoverageThreshold)
    @Test fun rejectsGarbage() {
        bad("not xml at all"); bad("<other/>"); bad("<fontlens-backup version=\"1\"/>")
        assertTrue(BackupXml.parse(ByteArray(0), base) is BackupXml.Parsed.Invalid)
        assertTrue(BackupXml.parse(byteArrayOf(0, 1, 2, -1, -2), base) is BackupXml.Parsed.Invalid)
    }
    @Test fun rejectsNewerVersionAndBadValues() {
        bad("<fontlens-backup version=\"99\"><settings/><favorites/></fontlens-backup>")
        bad("<fontlens-backup version=\"1\"><settings><setting name=\"langCoverageThreshold\" value=\"500\"/></settings><favorites/></fontlens-backup>")
        bad("<fontlens-backup version=\"1\"><settings><setting name=\"glyphShowAll\" value=\"maybe\"/></settings><favorites/></fontlens-backup>")
        bad("<fontlens-backup version=\"1\"><settings><setting name=\"colorTheme\" value=\"PINK\"/></settings><favorites/></fontlens-backup>")
    }
    @Test fun rejectsDoctype() {
        bad("<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY a \"b\">]><fontlens-backup version=\"1\"><settings/><favorites/></fontlens-backup>")
    }
    @Test fun missingFieldsKeepCurrentValuesAndUnknownIgnored() {
        val r = ok("<fontlens-backup version=\"1\"><settings><setting name=\"futureThing\" value=\"1\"/><setting name=\"preferMetaSample\" value=\"true\"/></settings><favorites><font id=\"x\"/></favorites></fontlens-backup>")
        assertTrue(r.backup.settings.preferMetaSample)
        assertEquals(60, r.backup.settings.langCoverageThreshold)
    }
}
