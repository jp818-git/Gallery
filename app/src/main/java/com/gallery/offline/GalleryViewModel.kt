package com.gallery.offline

import android.app.Application
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gallery.offline.data.BinEntry
import com.gallery.offline.data.FolderGroup
import com.gallery.offline.data.MediaFile
import com.gallery.offline.data.MediaRepository
import com.gallery.offline.data.Prefs
import com.gallery.offline.data.RecycleBin
import com.gallery.offline.data.SecureEntry
import com.gallery.offline.data.SecureVault
import com.gallery.offline.data.TreeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Dest {
    data object Settings : Dest
    data object Secure : Dest
    data class Folder(val key: String) : Dest
    data class Images(val items: List<MediaFile>, val index: Int) : Dest
    data class Videos(val items: List<MediaFile>, val index: Int) : Dest
    data object Bin : Dest
}

class GalleryViewModel(app: Application) : AndroidViewModel(app) {
    val repo = MediaRepository(app)
    val vault = SecureVault(app)
    val bin = RecycleBin(app)
    private val prefs = Prefs(app)

    var trees by mutableStateOf<List<TreeInfo>>(emptyList()); private set
    var files by mutableStateOf<List<MediaFile>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    var stack by mutableStateOf<List<Dest>>(emptyList()); private set
    var selected by mutableStateOf<Set<String>>(emptySet()); private set
    var themeMode by mutableIntStateOf(prefs.themeMode); private set
    var hasPin by mutableStateOf(prefs.hasPin); private set
    var biometric by mutableStateOf(prefs.biometric); private set
    var recycleEnabled by mutableStateOf(prefs.recycleBin); private set
    var binItems by mutableStateOf<List<BinEntry>>(emptyList()); private set
    var unlocked by mutableStateOf(false); private set
    var secureItems by mutableStateOf<List<SecureEntry>>(emptyList()); private set
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    val groups: List<FolderGroup> by derivedStateOf {
        files.groupBy { it.parentUri.toString() }
            .map { (k, v) -> FolderGroup(k, v[0].folderPath.substringAfterLast('/'), v[0].folderPath, v) }
            .sortedByDescending { it.files[0].modified }
    }

    private var scanJob: Job? = null
    private var failedPins = 0
    private var lockedUntil = 0L

    private fun msg(s: String) { messages.tryEmit(s) }

    // ---- navigation / selection ----------------------------------------------------------
    fun push(d: Dest) { stack = stack + d; selected = emptySet() }
    fun pop() {
        if (stack.isEmpty()) return
        if (stack.last() == Dest.Secure) lock()
        stack = stack.dropLast(1); selected = emptySet()
    }
    fun toggle(key: String) { selected = if (key in selected) selected - key else selected + key }
    fun selectAll(list: List<MediaFile>) { selected = list.mapTo(HashSet()) { it.key } }
    fun clearSelection() { selected = emptySet() }

    // ---- folders & scanning --------------------------------------------------------------
    fun refresh() {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            loading = true
            binItems = withContext(Dispatchers.IO) { bin.purgeExpired(); bin.list() }
            val scans = withContext(Dispatchers.IO) { repo.persistedTrees().map { repo.scan(it) } }
            trees = scans.map { it.info }
            files = scans.flatMap { it.files }
                .distinctBy { (it.uri.authority ?: "") + DocumentsContract.getDocumentId(it.uri) }
                .sortedByDescending { it.modified }
            val keys = files.mapTo(HashSet()) { it.key }
            selected = selected.filterTo(HashSet()) { it in keys }
            loading = false
        }
    }

    fun addTree(uri: Uri) {
        try { repo.addTree(uri); msg("Folder added") } catch (_: Exception) { msg("Could not keep access to that folder") }
        refresh()
    }

    fun removeTree(uri: Uri) { repo.removeTree(uri); msg("Folder removed from Gallery (files untouched)"); refresh() }

    // ---- file operations -----------------------------------------------------------------
    fun delete(list: List<MediaFile>) {
        viewModelScope.launch {
            val recycle = recycleEnabled
            val done: List<MediaFile> = withContext(Dispatchers.IO) {
                if (recycle) bin.moveIn(list) { repo.delete(it) }.first else list.filter { repo.delete(it) }
            }
            val verb = if (recycle) "Moved to Recycle Bin:" else "Deleted"
            msg(if (done.size == list.size) "$verb ${done.size}" else "$verb ${done.size} of ${list.size}; the rest could not be removed")
            dropFromViewer(done.mapTo(HashSet()) { it.key }); selected = emptySet(); refresh()
        }
    }

    fun rename(f: MediaFile, newName: String) {
        val name = newName.trim()
        if (name.isEmpty() || name == f.name) return
        val finalName = if ('.' !in name && '.' in f.name) name + "." + f.name.substringAfterLast('.') else name
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) { repo.rename(f, finalName) }
            if (uri == null) { msg("This location does not allow renaming"); return@launch }
            val nf = f.copy(uri = uri, name = finalName)
            val top = stack.lastOrNull()
            if (top is Dest.Images) stack = stack.dropLast(1) + top.copy(items = top.items.map { if (it.key == f.key) nf else it })
            msg("Renamed"); refresh()
        }
    }

    private fun dropFromViewer(removed: Set<String>) {
        when (val top = stack.lastOrNull()) {
            is Dest.Images -> {
                val left = top.items.filter { it.key !in removed }
                stack = if (left.isEmpty()) stack.dropLast(1) else stack.dropLast(1) + top.copy(items = left)
            }
            is Dest.Videos -> {
                val left = top.items.filter { it.key !in removed }
                stack = if (left.isEmpty()) stack.dropLast(1) else stack.dropLast(1) + top.copy(items = left)
            }
            else -> {}
        }
    }

    fun moveToSecure(list: List<MediaFile>) {
        if (!hasPin) { msg("Set up a PIN first: Settings › Secure Folder"); return }
        val imgs = list.filter { !it.isVideo }
        if (imgs.isEmpty()) { msg("Only images can be moved to the Secure Folder"); return }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { vault.moveToVault(imgs) { repo.delete(it) } }
            msg(if (r.failed.isEmpty()) "Moved ${r.moved} to Secure Folder" else "Moved ${r.moved}. Kept unchanged: ${r.failed.joinToString()}")
            dropFromViewer(imgs.filter { it.name !in r.failed }.mapTo(HashSet()) { it.key })
            selected = emptySet(); refresh()
        }
    }

    // ---- secure folder -------------------------------------------------------------------
    fun setPin(pin: String) { prefs.setPin(pin); hasPin = true; unlock() }

    /** Returns an error message, or null when unlocked. */
    fun tryPin(pin: String): String? {
        val now = System.currentTimeMillis()
        if (now < lockedUntil) return "Too many attempts. Try again in ${(lockedUntil - now) / 1000 + 1}s"
        if (prefs.verifyPin(pin)) { failedPins = 0; unlock(); return null }
        if (++failedPins >= 5) { lockedUntil = now + 30_000; failedPins = 0 }
        return "Incorrect PIN"
    }

    fun unlock() { unlocked = true; loadSecure() }
    fun lock() { unlocked = false; secureItems = emptyList() }
    fun loadSecure() { viewModelScope.launch { secureItems = withContext(Dispatchers.IO) { vault.list() } } }

    fun restore(entries: List<SecureEntry>) {
        viewModelScope.launch {
            val errors = withContext(Dispatchers.IO) { entries.mapNotNull { vault.restore(it) } }
            msg(if (errors.isEmpty()) "Restored ${entries.size}" else "${entries.size - errors.size} restored. ${errors.first()}")
            loadSecure(); refresh()
        }
    }

    fun deleteSecure(entries: List<SecureEntry>) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { entries.forEach { vault.deletePermanently(it) } }
            msg("Permanently deleted ${entries.size}"); loadSecure()
        }
    }

    // ---- recycle bin ---------------------------------------------------------------------
    fun setRecycle(on: Boolean) { prefs.recycleBin = on; recycleEnabled = on }

    fun restoreBin(entries: List<BinEntry>) {
        viewModelScope.launch {
            val errors = withContext(Dispatchers.IO) { entries.mapNotNull { bin.restore(it) } }
            msg(if (errors.isEmpty()) "Restored ${entries.size}" else "${entries.size - errors.size} restored. ${errors.first()}")
            binItems = withContext(Dispatchers.IO) { bin.list() }; refresh()
        }
    }

    fun deleteBin(entries: List<BinEntry>) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { bin.deleteForever(entries) }
            msg("Permanently deleted ${entries.size}")
            binItems = withContext(Dispatchers.IO) { bin.list() }
        }
    }

    // ---- settings ------------------------------------------------------------------------
    fun setTheme(mode: Int) { prefs.themeMode = mode; themeMode = mode }
    fun setBiometricEnabled(on: Boolean) { prefs.biometric = on; biometric = on }
}
