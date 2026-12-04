package com.gallery.offline.data

import android.net.Uri

data class MediaFile(
    val uri: Uri,
    val name: String,
    val mime: String,
    val size: Long,
    val modified: Long,
    val folderPath: String,
    val parentUri: Uri,
    val treeUri: Uri,
) {
    val isVideo: Boolean get() = mime.startsWith("video/")
    val key: String get() = uri.toString()
}

data class TreeInfo(val uri: Uri, val name: String, val available: Boolean)
data class TreeScan(val info: TreeInfo, val files: List<MediaFile>)
data class FolderGroup(val key: String, val name: String, val path: String, val files: List<MediaFile>)

data class SecureEntry(
    val id: String,
    val name: String,
    val mime: String,
    val size: Long,
    val added: Long,
    val parentUri: String,
    val folderPath: String,
    val sha: String,
)

data class BinEntry(
    val id: String,
    val stored: String,
    val name: String,
    val mime: String,
    val size: Long,
    val deletedAt: Long,
    val parentUri: String,
    val folderPath: String,
) {
    val isVideo: Boolean get() = mime.startsWith("video/")
}
