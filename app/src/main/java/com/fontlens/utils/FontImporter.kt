package com.fontlens.utils

import android.content.Context
import android.net.Uri
import com.fontlens.data.FontItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Fonts opened from other apps only come with a temporary read grant. To add one to the library we copy it
 * into app storage so the library entry keeps working after the grant (or the app process) is gone.
 */
object FontImporter {

    private const val DIR = "imported"

    suspend fun copyIntoLibrary(context: Context, font: FontItem): FontItem? = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.filesDir, DIR).apply { mkdirs() }
            val ext = FontLoader.getFileName(context, font.uri).substringAfterLast('.', "ttf").lowercase()
                .takeIf { it in FontLoader.FONT_EXTENSIONS } ?: "ttf"
            val safe = font.displayName.filter { it.isLetterOrDigit() }.take(40).ifEmpty { "font" }
            val dest = File(dir, "${font.id.hashCode().toUInt()}_$safe.$ext")
            context.contentResolver.openInputStream(font.uri)?.use { input ->
                dest.outputStream().use { input.copyTo(it) }
            } ?: return@withContext null
            font.copy(uri = Uri.fromFile(dest), folderPath = "", sourceFolder = "")
        } catch (_: Exception) { null }
    }
}
