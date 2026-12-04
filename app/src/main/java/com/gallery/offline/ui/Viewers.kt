@file:OptIn(ExperimentalMaterial3Api::class)

package com.gallery.offline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem as PlayerItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.gallery.offline.GalleryViewModel
import com.gallery.offline.Dest
import com.gallery.offline.data.MediaFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Pinch-zoom + pan + double-tap. Single-finger drags are NOT consumed at 1x so the pager can swipe. */
@Composable
fun Zoomable(onTap: () -> Unit, content: @Composable () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize().clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val ev = awaitPointerEvent()
                        if (ev.changes.size > 1 || scale > 1f) {
                            val ns = (scale * ev.calculateZoom()).coerceIn(1f, 5f)
                            val pan = ev.calculatePan()
                            val mx = size.width * (ns - 1) / 2f
                            val my = size.height * (ns - 1) / 2f
                            offset = if (ns == 1f) Offset.Zero
                            else Offset((offset.x + pan.x).coerceIn(-mx, mx), (offset.y + pan.y).coerceIn(-my, my))
                            scale = ns
                            ev.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                }
            }
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
fun ImageViewer(vm: GalleryViewModel, d: Dest.Images) {
    ForceLightBarIcons()
    val ctx = LocalContext.current
    val items = d.items
    val pager = rememberPagerState(initialPage = d.index.coerceIn(0, (items.size - 1).coerceAtLeast(0))) { items.size }
    var chrome by remember { mutableStateOf(true) }
    var info by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var securing by remember { mutableStateOf(false) }
    val cur = items.getOrNull(pager.currentPage) ?: return

    Box(
        Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
            var total = 0f
            detectVerticalDragGestures(
                onDragStart = { total = 0f },
                onDragEnd = { if (total < -140f) info = true },
                onVerticalDrag = { _, dy -> total += dy },
            )
        }
    ) {
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { items[it].key }) { page ->
            Zoomable(onTap = { chrome = !chrome }) {
                AsyncImage(items[page].uri, items[page].name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
        if (chrome) CompositionLocalProvider(LocalContentColor provides Color.White) {
            Row(
                Modifier.fillMaxWidth().background(Color(0x88000000)).statusBarsPadding(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackButton(vm::pop)
                Text(cur.name, Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { ctx.startActivity(vm.repo.shareIntent(listOf(cur))) }) { Icon(Icons.Default.Share, "Share") }
                IconButton(onClick = { info = true }) { Icon(Icons.Default.Info, "Properties") }
                IconButton(onClick = { renaming = true }) { Icon(Icons.Default.Edit, "Rename") }
                IconButton(onClick = { securing = true }) { Icon(Icons.Default.Lock, "Move to Secure Folder") }
                IconButton(onClick = { deleting = true }) { Icon(Icons.Default.Delete, "Delete") }
            }
        }
    }

    if (info) ModalBottomSheet(onDismissRequest = { info = false }) {
        val rows by produceState<List<Pair<String, String>>>(emptyList(), cur.key) {
            value = withContext(Dispatchers.IO) { vm.repo.details(cur) }
        }
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp).verticalScroll(rememberScrollState())) {
            Text("Properties", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 12.dp))
            rows.forEach { (k, v) ->
                Row(Modifier.padding(vertical = 4.dp)) {
                    Text(k, Modifier.width(120.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(v)
                }
            }
        }
    }
    if (renaming) RenameDialog(cur, onDismiss = { renaming = false }) { vm.rename(cur, it) }
    if (deleting) DeleteDialog(vm, 1, onConfirm = { vm.delete(listOf(cur)) }, onDismiss = { deleting = false })
    if (securing) ConfirmDialog("Move to Secure Folder?",
        "The image is encrypted first; the original is deleted only after the encrypted copy is verified.", "Move",
        onConfirm = { vm.moveToSecure(listOf(cur)) }, onDismiss = { securing = false })
}

@Composable
private fun RenameDialog(f: MediaFile, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(f.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename file") },
        text = { OutlinedTextField(text, { text = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onConfirm(text); onDismiss() }) { Text("Rename") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun VideoViewer(vm: GalleryViewModel, d: Dest.Videos) {
    ForceLightBarIcons()
    val ctx = LocalContext.current
    val items = d.items
    val pager = rememberPagerState(initialPage = d.index.coerceIn(0, (items.size - 1).coerceAtLeast(0))) { items.size }
    val player = remember { ExoPlayer.Builder(ctx).build() }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(player) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) player.pause() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); player.release() }
    }
    // One shared player: it (re)loads whenever the swipe settles on a different video.
    val settled = items.getOrNull(pager.settledPage)
    LaunchedEffect(settled?.key) {
        settled?.let { player.setMediaItem(PlayerItem.fromUri(it.uri)); player.prepare(); player.playWhenReady = true }
    }
    var deleting by remember { mutableStateOf(false) }
    val cur = items.getOrNull(pager.currentPage) ?: return
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { items[it].key }) { page ->
            // PlayerView's controller provides play/pause, seek bar, elapsed and total duration.
            AndroidView(
                factory = { c -> PlayerView(c).apply { useController = true } },
                update = { v -> v.player = if (page == pager.settledPage) player else null },
                modifier = Modifier.fillMaxSize(),
            )
        }
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Row(Modifier.fillMaxWidth().background(Color(0x66000000)).statusBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
                BackButton(vm::pop)
                Text(cur.name, Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { ctx.startActivity(vm.repo.shareIntent(listOf(cur))) }) { Icon(Icons.Default.Share, "Share") }
                IconButton(onClick = { deleting = true }) { Icon(Icons.Default.Delete, "Delete") }
            }
        }
    }
    if (deleting) DeleteDialog(vm, 1, onConfirm = { vm.delete(listOf(cur)) }, onDismiss = { deleting = false })
}
