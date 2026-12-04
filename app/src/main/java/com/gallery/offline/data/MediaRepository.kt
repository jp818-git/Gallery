package com.gallery.offline.data

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.text.format.Formatter
import androidx.exifinterface.media.ExifInterface
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.ConcurrentHashMap

/**
 * The ONLY source of media for the app. It enumerates exclusively the folder trees the user
 * granted through the Storage Access Framework. No MediaStore, no broad storage permission.
 */
class MediaRepository(private val ctx: Context) {
    private val cr: ContentResolver = ctx.contentResolver
    private val durations = ConcurrentHashMap<String, Long>()
    private val rw = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private val proj = arrayOf(
        Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
        Document.COLUMN_LAST_MODIFIED, Document.COLUMN_SIZE,
    )

    // ---- folder access -------------------------------------------------------------------
    fun persistedTrees(): List<Uri> = cr.persistedUriPermissions
        .filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }
        .map { it.uri }

    fun addTree(uri: Uri) {
        try { cr.takePersistableUriPermission(uri, rw) }
        catch (_: Exception) { cr.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    fun removeTree(uri: Uri) {
        try { cr.releasePersistableUriPermission(uri, rw) }
        catch (_: Exception) { runCatching { cr.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
    }

    // ---- recursive scan ------------------------------------------------------------------
    fun scan(tree: Uri): TreeScan {
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val rootName = runCatching { queryName(tree, rootId) }.getOrNull()
            ?: rootId.substringAfterLast(':').ifEmpty { "Storage" }
        return try {
            val out = ArrayList<MediaFile>()
            walk(tree, rootId, rootName, 0, out)
            TreeScan(TreeInfo(tree, rootName, true), out)
        } catch (_: Exception) {
            // Revoked permission, unmounted SD card, provider gone…
            TreeScan(TreeInfo(tree, rootName, false), emptyList())
        }
    }

    private fun queryName(tree: Uri, docId: String): String? {
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
        cr.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) return it.getString(0)
        }
        return null
    }

    private fun walk(tree: Uri, docId: String, path: String, depth: Int, out: MutableList<MediaFile>) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
        val dirs = ArrayList<Pair<String, String>>()
        val cursor = cr.query(children, proj, null, null, null)
        if (cursor == null) { if (depth == 0) throw IOException("unavailable") else return }
        cursor.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                val mime = c.getString(2) ?: ""
                if (mime == Document.MIME_TYPE_DIR) {
                    if (!name.startsWith(".")) dirs += id to name
                } else if (mime.startsWith("image/") || mime.startsWith("video/")) {
                    out += MediaFile(
                        uri = DocumentsContract.buildDocumentUriUsingTree(tree, id),
                        name = name, mime = mime, size = c.getLong(4), modified = c.getLong(3),
                        folderPath = path, parentUri = parent, treeUri = tree,
                    )
                }
            }
        }
        for ((id, name) in dirs) {
            try { walk(tree, id, "$path/$name", depth + 1, out) } catch (_: Exception) { /* skip unreadable subfolder */ }
        }
    }

    // ---- file operations -----------------------------------------------------------------
    fun delete(f: MediaFile): Boolean = try { DocumentsContract.deleteDocument(cr, f.uri) } catch (_: Exception) { false }

    /** Returns the new document URI, or null when the provider refuses. */
    fun rename(f: MediaFile, newName: String): Uri? = try {
        DocumentsContract.renameDocument(cr, f.uri, newName)?.let {
            DocumentsContract.buildDocumentUriUsingTree(f.treeUri, DocumentsContract.getDocumentId(it))
        }
    } catch (_: Exception) { null }

    fun shareIntent(files: List<MediaFile>): Intent {
        val send = if (files.size == 1) {
            Intent(Intent.ACTION_SEND).apply { type = files[0].mime; putExtra(Intent.EXTRA_STREAM, files[0].uri) }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = when {
                    files.all { !it.isVideo } -> "image/*"
                    files.all { it.isVideo } -> "video/*"
                    else -> "*/*"
                }
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files.map { it.uri }))
            }
        }
        val clip = ClipData.newRawUri(null, files[0].uri)
        files.drop(1).forEach { clip.addItem(ClipData.Item(it.uri)) }
        send.clipData = clip
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, null)
    }

    // ---- metadata ------------------------------------------------------------------------
    fun durationMs(f: MediaFile): Long = durations.getOrPut(f.key) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, f.uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) { 0L } finally { runCatching { r.release() } }
    }

    fun details(f: MediaFile): List<Pair<String, String>> {
        val rows = mutableListOf(
            "Name" to f.name,
            "Type" to f.mime,
            "Size" to Formatter.formatFileSize(ctx, f.size),
            "Modified" to DateFormat.getDateTimeInstance().format(Date(f.modified)),
            "Folder" to f.folderPath,
        )
        if (f.isVideo) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(ctx, f.uri)
                val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                if (w != null && h != null) rows.add(2, "Dimensions" to "$w × $h")
            } catch (_: Exception) {} finally { runCatching { r.release() } }
        } else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            runCatching { cr.openInputStream(f.uri)?.use { BitmapFactory.decodeStream(it, null, o) } }
            if (o.outWidth > 0) rows.add(2, "Dimensions" to "${o.outWidth} × ${o.outHeight}")
            runCatching {
                cr.openInputStream(f.uri)?.use { s ->
                    val ex = ExifInterface(s)
                    listOf(
                        "Camera make" to ExifInterface.TAG_MAKE, "Camera model" to ExifInterface.TAG_MODEL,
                        "Taken" to ExifInterface.TAG_DATETIME_ORIGINAL, "Exposure" to ExifInterface.TAG_EXPOSURE_TIME,
                        "Aperture" to ExifInterface.TAG_F_NUMBER, "ISO" to ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
                        "Focal length" to ExifInterface.TAG_FOCAL_LENGTH,
                    ).forEach { (label, tag) -> ex.getAttribute(tag)?.let { rows += label to it } }
                    ex.latLong?.let { rows += "Location" to "%.5f, %.5f".format(it[0], it[1]) }
                }
            }
        }
        return rows
    }
}
