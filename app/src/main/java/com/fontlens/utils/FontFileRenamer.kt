package com.fontlens.utils

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.File

/** Reads and changes the real file name behind a font URI. */
object FontFileRenamer {

    sealed class Result {
        data class Success(val newUri: Uri, val newFileName: String) : Result()
        data class Failure(val reason: String) : Result()
    }

    /** Full original file name including extension, or null when unknown. */
    fun fileName(ctx: Context, uri: Uri): String? = try {
        when (uri.scheme) {
            "file" -> uri.path?.let { File(it).name }
            "content" -> ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
            else -> null
        }?.takeIf { it.isNotBlank() }
    } catch (_: Exception) { null }

    /** Renames the file itself; the extension of [currentFileName] is always preserved. Blocking: call off the main thread. */
    fun rename(ctx: Context, uri: Uri, currentFileName: String, newBase: String): Result {
        val base = FileNames.sanitizeBase(newBase) ?: return Result.Failure("invalid file name")
        val ext = FileNames.split(currentFileName).second
        val target = base + ext
        if (target == currentFileName) return Result.Success(uri, currentFileName)
        return try {
            when (uri.scheme) {
                "file" -> {
                    val src = File(uri.path ?: return Result.Failure("no path"))
                    val dst = File(src.parentFile, target)
                    if (dst.exists()) return Result.Failure("a file named \"$target\" already exists")
                    if (!src.renameTo(dst)) return Result.Failure("rename refused by the file system")
                    Result.Success(Uri.fromFile(dst), target)
                }
                "content" -> {
                    val flags = ctx.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getInt(0) else 0 } ?: 0
                    if (flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME == 0)
                        return Result.Failure("this location doesn't allow renaming")
                    val renamed = DocumentsContract.renameDocument(ctx.contentResolver, uri, target)
                        ?: return Result.Failure("rename refused by the file provider")
                    Result.Success(renamed, fileName(ctx, renamed) ?: target)
                }
                else -> Result.Failure("unsupported location")
            }
        } catch (e: Exception) { Result.Failure(e.message ?: e.javaClass.simpleName) }
    }
}
