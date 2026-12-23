package com.sahalikhon.yoink.util

import android.content.Context
import java.io.File

/**
 * Temporary-file accounting for the settings "clear temporary files" action.
 *
 * Covers the app cache (internal + external), which is where probe configs,
 * thumbnail caches and share copies live. The displayed size also includes
 * per-job work folders with partial downloads (work/<id>), so the number is
 * honest; clearing deliberately does NOT delete those partials (a paused
 * download must still resume) and never touches the extracted
 * yt-dlp/Python/FFmpeg runtime (noBackupFilesDir).
 *
 * Both functions walk the file tree: call them off the main thread.
 */
object TempFiles {

    /** Cache bytes plus partial-download work-dir bytes (displayed size). */
    fun sizeBytes(context: Context): Long =
        tempRoots(context).sumOf { root -> treeSize(root) } +
            workRoots(context).sumOf { root -> treeSize(root) }

    /**
     * Deletes the contents of every temporary root (the roots themselves stay).
     * Returns how many bytes were freed.
     */
    fun clear(context: Context): Long {
        var freed = 0L
        for (root in tempRoots(context)) {
            val children = root.listFiles() ?: continue
            for (child in children) {
                val size = treeSize(child)
                if (deleteTree(child)) freed += size
            }
        }
        return freed
    }

    /** Per-job partial downloads: counted in the size, never cleared here. */
    private fun workRoots(context: Context): List<File> =
        listOfNotNull(context.getExternalFilesDir(null), context.filesDir)
            .map { File(it, "work") }
            .filter { it.isDirectory }
            .distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }

    private fun tempRoots(context: Context): List<File> =
        listOfNotNull(context.cacheDir, context.externalCacheDir)
            .filter { it.isDirectory }
            .distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }

    private fun treeSize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        val children = file.listFiles() ?: return 0L
        return children.sumOf { treeSize(it) }
    }

    private fun deleteTree(file: File): Boolean {
        if (file.isDirectory) {
            file.listFiles()?.forEach { deleteTree(it) }
        }
        return file.delete()
    }
}
