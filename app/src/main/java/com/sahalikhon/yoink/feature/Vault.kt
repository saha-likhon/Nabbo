package com.sahalikhon.yoink.feature

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class VaultItem(
    val id: String,
    val fileName: String,
    val title: String,
    val mime: String,
    val sizeBytes: Long,
    val addedAt: Long
)

/**
 * Private vault: files live in app-internal storage (filesDir/vault), which
 * other apps and the gallery cannot see. A small JSON index keeps the display
 * title/mime. Moving out publishes the file back to Download/Nabbo.
 */
object VaultStore {
    private fun dir(context: Context): File =
        File(context.filesDir, "vault").apply { mkdirs() }

    private fun indexFile(context: Context): File = File(dir(context), "index.json")

    fun list(context: Context): List<VaultItem> {
        val file = indexFile(context)
        if (!file.exists()) return emptyList()
        val array = runCatching { JSONArray(file.readText()) }.getOrNull() ?: return emptyList()
        val items = ArrayList<VaultItem>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val item = VaultItem(
                id = o.optString("id"),
                fileName = o.optString("fileName"),
                title = o.optString("title"),
                mime = o.optString("mime", "application/octet-stream"),
                sizeBytes = o.optLong("size"),
                addedAt = o.optLong("addedAt")
            )
            if (item.id.isNotBlank() && File(dir(context), item.fileName).exists()) items += item
        }
        return items.sortedByDescending { it.addedAt }
    }

    private fun saveIndex(context: Context, items: List<VaultItem>) {
        val array = JSONArray()
        items.forEach { item ->
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("fileName", item.fileName)
                    .put("title", item.title)
                    .put("mime", item.mime)
                    .put("size", item.sizeBytes)
                    .put("addedAt", item.addedAt)
            )
        }
        // Atomic replace: process death mid-write must not corrupt the
        // index and orphan every vault file.
        val tmp = File(dir(context), "index.json.tmp")
        tmp.writeText(array.toString())
        if (!tmp.renameTo(indexFile(context))) {
            indexFile(context).writeText(array.toString())
            tmp.delete()
        }
    }

    fun fileFor(context: Context, item: VaultItem): File = File(dir(context), item.fileName)

    /**
     * Copies [source] into the vault. Returns the stored item, or null on
     * failure. The caller deletes the original only after this succeeds.
     */
    fun moveIn(context: Context, source: Uri, title: String, mime: String): VaultItem? {
        var targetFile: File? = null
        return runCatching {
            val id = System.currentTimeMillis().toString() + "_" +
                (0..9999).random().toString()
            val ext = title.substringAfterLast('.', "")
                .takeIf { it.length in 1..5 && it.all { c -> c.isLetterOrDigit() } }
            val storedName = if (ext != null) "$id.$ext" else id
            val target = File(dir(context), storedName).also { targetFile = it }
            val input = context.contentResolver.openInputStream(source)
                ?: return null
            input.use { ins -> target.outputStream().use { ins.copyTo(it) } }
            if (!target.exists() || target.length() == 0L) {
                target.delete()
                return null
            }
            val item = VaultItem(
                id = id,
                fileName = storedName,
                title = title.ifBlank { storedName },
                mime = mime.ifBlank { "application/octet-stream" },
                sizeBytes = target.length(),
                addedAt = System.currentTimeMillis()
            )
            saveIndex(context, list(context) + item)
            item
        }.getOrElse {
            // Partial copy (e.g. storage full) must not linger invisibly.
            targetFile?.delete()
            null
        }
    }

    /** Publishes the file back to Download/Nabbo and removes it from the vault. */
    fun moveOut(context: Context, item: VaultItem): Boolean {
        val source = fileFor(context, item)
        if (!source.exists()) return false
        val displayName = item.title.ifBlank { item.fileName }.replace("/", "_").replace("\\", "_")
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                    put(MediaStore.Downloads.MIME_TYPE, item.mime)
                    put(
                        MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/Nabbo"
                    )
                }
                values.put(MediaStore.Downloads.IS_PENDING, 1)
                val uri = context.contentResolver.insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI, values
                ) ?: return@runCatching false
                try {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        source.inputStream().use { it.copyTo(out) }
                    } ?: throw IllegalStateException("no output stream")
                    val done = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    context.contentResolver.update(uri, done, null, null)
                    true
                } catch (t: Throwable) {
                    // Do not leave an empty/partial file in Downloads.
                    runCatching { context.contentResolver.delete(uri, null, null) }
                    throw t
                }
            } else {
                @Suppress("DEPRECATION")
                val downloads = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS
                )
                val folder = File(downloads, "Nabbo").apply { mkdirs() }
                var target = File(folder, displayName)
                var counter = 1
                while (target.exists()) {
                    val base = displayName.substringBeforeLast('.', displayName)
                    val ext = displayName.substringAfterLast('.', "")
                    target = File(folder, if (ext.isEmpty()) "$base ($counter)" else "$base ($counter).$ext")
                    counter++
                }
                source.inputStream().use { ins -> target.outputStream().use { ins.copyTo(it) } }
                true
            }
        }.getOrDefault(false)
        if (ok) {
            source.delete()
            saveIndex(context, list(context).filterNot { it.id == item.id })
        }
        return ok
    }

    fun delete(context: Context, item: VaultItem) {
        fileFor(context, item).delete()
        saveIndex(context, list(context).filterNot { it.id == item.id })
    }
}
