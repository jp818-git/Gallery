@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.gallery.offline.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import coil3.compose.AsyncImage
import com.gallery.offline.Dest
import com.gallery.offline.GalleryViewModel
import com.gallery.offline.data.MediaFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun GalleryApp(vm: GalleryViewModel, activity: FragmentActivity) {
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    BackHandler(enabled = vm.stack.isNotEmpty() || vm.selected.isNotEmpty()) {
        if (vm.selected.isNotEmpty()) vm.clearSelection() else vm.pop()
    }
    Box(Modifier.fillMaxSize()) {
        MainScaffold(vm)
        when (val d = vm.stack.lastOrNull()) {
            null -> {}
            Dest.Settings -> Overlay { SettingsScreen(vm, activity) }
            Dest.Secure -> Overlay { SecureScreen(vm, activity) }
            is Dest.Folder -> Overlay { FolderScreen(vm, d.key) }
            is Dest.Images -> Overlay { ImageViewer(vm, d) }
            is Dest.Videos -> Overlay { VideoViewer(vm, d) }
            Dest.Bin -> Overlay { BinScreen(vm) }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}

@Composable
private fun Overlay(content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
}

private data class Tab(val label: String, val icon: ImageVector)
private val tabs = listOf(Tab("Folder", Icons.Default.Folder), Tab("Pictures", Icons.Default.Image), Tab("Videos", Icons.Default.VideoLibrary))

@Composable
private fun MainScaffold(vm: GalleryViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val wide = LocalConfiguration.current.screenWidthDp >= 600   // tablets / landscape -> navigation rail
    val pictures = remember(vm.files) { vm.files.filter { !it.isVideo } }
    val videos = remember(vm.files) { vm.files.filter { it.isVideo } }
    val selecting = vm.selected.isNotEmpty()
    val selectTab = { i: Int -> tab = i; vm.clearSelection() }

    Scaffold(
        topBar = {
            if (selecting) SelectionBar(vm, if (tab == 2) videos else pictures, allowSecure = tab == 1)
            else TopAppBar(
                title = { Text(tabs[tab].label) },
                actions = { IconButton(onClick = { vm.push(Dest.Settings) }) { Icon(Icons.Default.Settings, "Settings") } },
            )
        },
        bottomBar = {
            if (!wide) NavigationBar {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(selected = tab == i, onClick = { selectTab(i) }, icon = { Icon(t.icon, null) }, label = { Text(t.label) })
                }
            }
        },
    ) { pad ->
        Row(Modifier.padding(pad).fillMaxSize()) {
            if (wide) NavigationRail {
                tabs.forEachIndexed { i, t ->
                    NavigationRailItem(selected = tab == i, onClick = { selectTab(i) }, icon = { Icon(t.icon, null) }, label = { Text(t.label) })
                }
            }
            Box(Modifier.weight(1f)) {
                when (tab) {
                    0 -> FolderTab(vm)
                    1 -> MediaGrid(pictures, vm, "No pictures in the selected folders.") { f ->
                        vm.push(Dest.Images(pictures, pictures.indexOfFirst { it.key == f.key }))
                    }
                    else -> MediaGrid(videos, vm, "No videos in the selected folders.") { f -> vm.push(Dest.Videos(videos, videos.indexOfFirst { it.key == f.key })) }
                }
            }
        }
    }
}

@Composable
fun SelectionBar(vm: GalleryViewModel, scope: List<MediaFile>, allowSecure: Boolean) {
    val ctx = LocalContext.current
    val chosen = scope.filter { it.key in vm.selected }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmSecure by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text("${chosen.size} selected") },
        navigationIcon = { IconButton(onClick = vm::clearSelection) { Icon(Icons.Default.Close, "Cancel selection") } },
        actions = {
            IconButton(onClick = { vm.selectAll(scope) }) { Icon(Icons.Default.SelectAll, "Select all") }
            IconButton(onClick = { if (chosen.isNotEmpty()) ctx.startActivity(vm.repo.shareIntent(chosen)) }) { Icon(Icons.Default.Share, "Share") }
            if (allowSecure) IconButton(onClick = { confirmSecure = true }) { Icon(Icons.Default.Lock, "Move to Secure Folder") }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Delete") }
        },
    )
    if (confirmDelete) DeleteDialog(vm, chosen.size, onConfirm = { vm.delete(chosen) }, onDismiss = { confirmDelete = false })
    if (confirmSecure) ConfirmDialog(
        "Move to Secure Folder?",
        "Images are encrypted into app-private storage. Originals are deleted only after the encrypted copy is verified. Videos are skipped.",
        "Move", onConfirm = { vm.moveToSecure(chosen) }, onDismiss = { confirmSecure = false })
}

@Composable
fun MediaGrid(files: List<MediaFile>, vm: GalleryViewModel, empty: String, onOpen: (MediaFile) -> Unit) {
    if (files.isEmpty()) { EmptyState(if (vm.loading) "Scanning selected folders…" else empty); return }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(112.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items(files, key = { it.key }) { f -> Thumb(f, vm, onOpen) }
    }
}

@Composable
private fun Thumb(f: MediaFile, vm: GalleryViewModel, onOpen: (MediaFile) -> Unit) {
    val isSel = f.key in vm.selected
    Box(
        Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(
                onClick = { if (vm.selected.isNotEmpty()) vm.toggle(f.key) else onOpen(f) },
                onLongClick = { vm.toggle(f.key) },
            )
    ) {
        AsyncImage(model = f.uri, contentDescription = f.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (f.isVideo) {
            val d by produceState(0L, f.key) { value = withContext(Dispatchers.IO) { vm.repo.durationMs(f) } }
            Row(
                Modifier.align(Alignment.BottomEnd).padding(4.dp)
                    .background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(14.dp))
                if (d > 0) Text(formatDuration(d), color = Color.White, fontSize = 11.sp)
            }
        }
        if (isSel) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)))
            Icon(Icons.Default.CheckCircle, "Selected", tint = Color.White, modifier = Modifier.align(Alignment.TopStart).padding(6.dp))
        }
    }
}

@Composable
private fun FolderTab(vm: GalleryViewModel) {
    if (vm.trees.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Text(
                "No folders selected yet.\nChoose the folders Gallery is allowed to show in Settings. Nothing else on your device is read.",
                textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = { vm.push(Dest.Settings) }, modifier = Modifier.padding(top = 16.dp)) { Text("Open Settings") }
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        if (vm.trees.any { !it.available }) item {
            ListItem(
                modifier = Modifier.clickable { vm.push(Dest.Settings) },
                leadingContent = { Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error) },
                headlineContent = { Text("Some folders are unavailable") },
                supportingContent = { Text("Open Settings to review or remove them.") },
            )
        }
        items(vm.groups, key = { it.key }) { g ->
            ListItem(
                modifier = Modifier.clickable { vm.push(Dest.Folder(g.key)) },
                leadingContent = {
                    AsyncImage(g.files[0].uri, null, Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                },
                headlineContent = { Text(g.name) },
                supportingContent = { Text("${g.files.size} items · ${g.path}", maxLines = 1) },
            )
        }
    }
}

@Composable
private fun FolderScreen(vm: GalleryViewModel, key: String) {
    val group = vm.groups.firstOrNull { it.key == key }
    LaunchedEffect(group == null, vm.loading) { if (group == null && !vm.loading) vm.pop() }
    if (group == null) return
    Scaffold(topBar = {
        if (vm.selected.isNotEmpty()) SelectionBar(vm, group.files, allowSecure = true)
        else TopAppBar(title = { Text(group.name) }, navigationIcon = { BackButton(vm::pop) })
    }) { pad ->
        Box(Modifier.padding(pad)) {
            MediaGrid(group.files, vm, "This folder is empty.") { f ->
                val vids = group.files.filter { it.isVideo }
                if (f.isVideo) vm.push(Dest.Videos(vids, vids.indexOfFirst { it.key == f.key })) else {
                    val imgs = group.files.filter { !it.isVideo }
                    vm.push(Dest.Images(imgs, imgs.indexOfFirst { it.key == f.key }))
                }
            }
        }
    }
}
