@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.gallery.offline.ui

import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.gallery.offline.GalleryViewModel
import com.gallery.offline.data.SecureEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun biometricAvailable(a: FragmentActivity) =
    BiometricManager.from(a).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

private fun promptBiometric(a: FragmentActivity, onOk: () -> Unit) {
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Unlock Secure Folder").setNegativeButtonText("Use PIN")
        .setAllowedAuthenticators(BIOMETRIC_STRONG).build()
    BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()
    }).authenticate(info)
}

@Composable
fun SecureScreen(vm: GalleryViewModel, activity: FragmentActivity) {
    // Hide the secure area from screenshots and the recents thumbnail.
    DisposableEffect(Unit) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    when {
        !vm.hasPin -> PinSetup(vm)
        !vm.unlocked -> PinEntry(vm, activity)
        else -> SecureGallery(vm)
    }
}

@Composable
private fun PinScaffold(title: String, vm: GalleryViewModel, content: @Composable () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text(title) }, navigationIcon = { BackButton(vm::pop) }) }) { pad ->
        Column(Modifier.padding(pad).padding(24.dp).fillMaxSize(), Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally) {
            Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun PinField(value: String, label: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, { onChange(it.filter(Char::isDigit).take(12)) }, label = { Text(label) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
    )
}

@Composable
private fun PinSetup(vm: GalleryViewModel) = PinScaffold("Set up Secure Folder", vm) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    Text("Choose a PIN (4–12 digits). There is no recovery if you forget it.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    PinField(a, "PIN") { a = it }
    PinField(b, "Confirm PIN") { b = it }
    err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(onClick = {
        err = when { a.length < 4 -> "PIN must be at least 4 digits"; a != b -> "PINs do not match"; else -> null }
        if (err == null) vm.setPin(a)
    }) { Text("Create PIN") }
}

@Composable
private fun PinEntry(vm: GalleryViewModel, activity: FragmentActivity) = PinScaffold("Secure Folder", vm) {
    var pin by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    val bio = vm.biometric && biometricAvailable(activity)
    LaunchedEffect(Unit) { if (bio) promptBiometric(activity) { vm.unlock() } }
    PinField(pin, "PIN") { pin = it }
    err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(onClick = { err = vm.tryPin(pin); pin = "" }, enabled = pin.length >= 4) { Text("Unlock") }
    if (bio) OutlinedButton(onClick = { promptBiometric(activity) { vm.unlock() } }) {
        Icon(Icons.Default.Fingerprint, null); Text("  Use biometrics")
    }
}

@Composable
private fun SecureThumb(e: SecureEntry, vm: GalleryViewModel, selected: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, e.id) {
        value = withContext(Dispatchers.IO) { vm.vault.bitmap(e, 320)?.asImageBitmap() }
    }
    Box(Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant).combinedClickable(onClick = onClick, onLongClick = onLong)) {
        bmp?.let { Image(it, e.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (selected) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)))
            Icon(Icons.Default.CheckCircle, "Selected", tint = Color.White, modifier = Modifier.align(Alignment.TopStart).padding(6.dp))
        }
    }
}

@Composable
private fun SecureGallery(vm: GalleryViewModel) {
    val items = vm.secureItems
    var sel by remember { mutableStateOf(setOf<String>()) }
    var viewing by remember { mutableStateOf<Int?>(null) }
    var confirmDelete by remember { mutableStateOf<List<SecureEntry>?>(null) }
    val chosen = items.filter { it.id in sel }

    Scaffold(topBar = {
        if (sel.isNotEmpty()) TopAppBar(
            title = { Text("${chosen.size} selected") },
            navigationIcon = { IconButton(onClick = { sel = emptySet() }) { Icon(Icons.Default.Close, "Cancel") } },
            actions = {
                IconButton(onClick = { sel = items.map { it.id }.toSet() }) { Icon(Icons.Default.SelectAll, "Select all") }
                IconButton(onClick = { vm.restore(chosen); sel = emptySet() }) { Icon(Icons.Default.Restore, "Restore") }
                IconButton(onClick = { confirmDelete = chosen }) { Icon(Icons.Default.Delete, "Delete permanently") }
            })
        else TopAppBar(title = { Text("Secure Folder") }, navigationIcon = { BackButton(vm::pop) })
    }) { pad ->
        Box(Modifier.padding(pad)) {
            if (items.isEmpty()) EmptyState("Nothing here yet.\nSelect pictures and tap the lock icon to move them in.")
            else LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                items(items, key = { it.id }) { e ->
                    SecureThumb(e, vm, e.id in sel,
                        onClick = { if (sel.isNotEmpty()) sel = if (e.id in sel) sel - e.id else sel + e.id else viewing = items.indexOf(e) },
                        onLong = { sel = if (e.id in sel) sel - e.id else sel + e.id })
                }
            }
        }
    }

    viewing?.let { start ->
        if (items.isEmpty()) { viewing = null; return@let }
        SecureViewer(vm, items, start, onClose = { viewing = null }, onDelete = { confirmDelete = listOf(it) })
    }
    confirmDelete?.let { list ->
        ConfirmDialog("Delete permanently?", "${list.size} item(s) will be erased and cannot be recovered.", "Delete",
            onConfirm = { vm.deleteSecure(list); sel = emptySet(); viewing = null }, onDismiss = { confirmDelete = null })
    }
}

@Composable
private fun SecureViewer(vm: GalleryViewModel, items: List<SecureEntry>, start: Int, onClose: () -> Unit, onDelete: (SecureEntry) -> Unit) {
    ForceLightBarIcons()
    androidx.activity.compose.BackHandler(onBack = onClose)
    val pager = rememberPagerState(start.coerceIn(0, items.size - 1)) { items.size }
    val cur = items.getOrNull(pager.currentPage) ?: return
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { items[it].id }) { page ->
            val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, items[page].id) {
                value = withContext(Dispatchers.IO) { vm.vault.bitmap(items[page], 2048)?.asImageBitmap() }
            }
            Zoomable(onTap = {}) { bmp?.let { Image(it, items[page].name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } }
        }
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Row(Modifier.fillMaxWidth().background(Color(0x88000000)).statusBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
                BackButton(onClose)
                Text(cur.name, Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { vm.restore(listOf(cur)); onClose() }) { Icon(Icons.Default.Restore, "Restore") }
                IconButton(onClick = { onDelete(cur) }) { Icon(Icons.Default.Delete, "Delete permanently") }
            }
        }
    }
}
