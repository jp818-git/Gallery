package com.gallery.offline.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/** App-private Recycle Bin. Items are copied in (verified) before the original is removed. */
class RecycleBin(ctx: Context) {
    private val dir = File(ctx.filesDir, "bin").apply { mkdirs() }
    private val indexFile = File(dir, "index.json")
    private val cr = ctx.contentResolver
    private val lock = Any()

    fun fileOf(e: BinEntry) = File(dir, e.stored)

    fun list(): List<BinEntry> = synchronized(lock) {
        try { read().sortedByDescending { it.deletedAt } } catch (_: Exception) { emptyList() }
    }

    private fun read(): MutableList<BinEntry> {
        if (!indexFile.exists()) return mutableListOf()
        val arr = JSONArray(indexFile.readText())
        return MutableList(arr.length()) {
            val o = arr.getJSONObject(it)
            BinEntry(o.getString("id"), o.getString("stored"), o.getString("name"), o.getString("mime"),
                o.getLong("size"), o.getLong("deleted"), o.getString("parent"), o.getString("path"))
        }
    }

    private fun write(list: List<BinEntry>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("stored", it.stored).put("name", it.name).put("mime", it.mime)
                .put("size", it.size).put("deleted", it.deletedAt).put("parent", it.parentUri).put("path", it.folderPath))
        }
        val tmp = File(dir, "index.tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(indexFile)) throw IOException("index write failed")
    }

    /** Returns (movedToBin, failed). The original is deleted only after the copy is verified and indexed. */
    fun moveIn(files: List<MediaFile>, deleteOriginal: (MediaFile) -> Boolean): Pair<List<MediaFile>, List<MediaFile>> =
        synchronized(lock) {
            val ok = mutableListOf<MediaFile>()
            val bad = mutableListOf<MediaFile>()
            for (f in files) {
                val id = UUID.randomUUID().toString()
                val ext = f.name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
                val out = File(dir, id + ext)
                var indexed = false
                try {
                    val copied = (cr.openInputStream(f.uri) ?: throw IOException("cannot open")).use { i ->
                        out.outputStream().use { o -> i.copyTo(o) }
                    }
                    if (out.length() != copied || (f.size > 0 && f.size != copied)) throw IOException("copy verification failed")
                    val idx = read()
                    idx += BinEntry(id, out.name, f.name, f.mime, copied, System.currentTimeMillis(), f.parentUri.toString(), f.folderPath)
                    write(idx); indexed = true
                    if (!deleteOriginal(f)) throw IOException("original could not be deleted")
                    ok += f
                } catch (_: Exception) {
                    if (indexed) runCatching { write(read().filter { it.id != id }) }
                    out.delete()
                    bad += f
                }
            }
            ok to bad
        }

    /** Returns null on success, otherwise a user-facing error. */
    fun restore(e: BinEntry): String? = synchronized(lock) {
        var created: Uri? = null
        try {
            created = DocumentsContract.createDocument(cr, Uri.parse(e.parentUri), e.mime, e.name)
                ?: return@synchronized "Original folder is not available"
            val src = fileOf(e)
            val copied = (cr.openOutputStream(created, "w") ?: throw IOException()).use { o -> src.inputStream().use { it.copyTo(o) } }
            if (copied != src.length()) {
                DocumentsContract.deleteDocument(cr, created)
                return@synchronized "Restore failed; item kept in the bin"
            }
            write(read().filter { it.id != e.id })
            src.delete()
            null
        } catch (_: Exception) {
            created?.let { runCatching { DocumentsContract.deleteDocument(cr, it) } }
            "Original folder is not available"
        }
    }

    fun deleteForever(entries: List<BinEntry>) = synchronized(lock) {
        try {
            val ids = entries.mapTo(HashSet()) { it.id }
            entries.forEach { fileOf(it).delete() }
            write(read().filter { it.id !in ids })
        } catch (_: Exception) {}
    }

    /** Removes items older than [RETENTION_DAYS]. */
    fun purgeExpired() {
        val cutoff = System.currentTimeMillis() - RETENTION_DAYS * DAY_MS
        val old = list().filter { it.deletedAt < cutoff }
        if (old.isNotEmpty()) deleteForever(old)
    }

    companion object {
        const val RETENTION_DAYS = 30L
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
