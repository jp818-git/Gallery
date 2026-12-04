@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.gallery.offline.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.gallery.offline.GalleryViewModel
import com.gallery.offline.data.BinEntry
import com.gallery.offline.data.RecycleBin

@Composable
fun BinScreen(vm: GalleryViewModel) {
    val items = vm.binItems
    var sel by remember { mutableStateOf(setOf<String>()) }
    var confirm by remember { mutableStateOf<List<BinEntry>?>(null) }
    val chosen = items.filter { it.id in sel }
    BackHandler(enabled = sel.isNotEmpty()) { sel = emptySet() }

    Scaffold(topBar = {
        if (sel.isNotEmpty()) TopAppBar(
            title = { Text("${chosen.size} selected") },
            navigationIcon = { IconButton(onClick = { sel = emptySet() }) { Icon(Icons.Default.Close, "Cancel selection") } },
            actions = {
                IconButton(onClick = { sel = items.map { it.id }.toSet() }) { Icon(Icons.Default.SelectAll, "Select all") }
                IconButton(onClick = { vm.restoreBin(chosen); sel = emptySet() }) { Icon(Icons.Default.Restore, "Restore") }
                IconButton(onClick = { confirm = chosen }) { Icon(Icons.Default.DeleteForever, "Delete forever") }
            })
        else TopAppBar(
            title = { Text("Recycle Bin") },
            navigationIcon = { BackButton(vm::pop) },
            actions = { IconButton(onClick = { confirm = items }, enabled = items.isNotEmpty()) { Icon(Icons.Default.DeleteSweep, "Empty bin") } },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Text(
                if (vm.recycleEnabled) "Items are deleted automatically after ${RecycleBin.RETENTION_DAYS} days. Long-press to select."
                else "Recycle Bin is turned off, so new deletions are permanent. Existing items still expire after ${RecycleBin.RETENTION_DAYS} days.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(16.dp, 8.dp),
            )
            if (items.isEmpty()) EmptyState("The Recycle Bin is empty.")
            else LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                items(items, key = { it.id }) { e ->
                    val selected = e.id in sel
                    val daysLeft = (RecycleBin.RETENTION_DAYS - (System.currentTimeMillis() - e.deletedAt) / RecycleBin.DAY_MS).coerceAtLeast(0)
                    val toggle = { sel = if (selected) sel - e.id else sel + e.id }
                    Box(Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant)
                        .combinedClickable(onClick = toggle, onLongClick = toggle)) {
                        AsyncImage(vm.bin.fileOf(e), e.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        Text("${daysLeft}d", color = Color.White, fontSize = 11.sp,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                                .background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp))
                        if (selected) {
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)))
                            Icon(Icons.Default.CheckCircle, "Selected", tint = Color.White, modifier = Modifier.align(Alignment.TopStart).padding(6.dp))
                        }
                    }
                }
            }
        }
    }

    confirm?.let { list ->
        ConfirmDialog(
            if (list.size == items.size && sel.isEmpty()) "Empty Recycle Bin?" else "Delete forever?",
            "${list.size} item(s) will be permanently erased and cannot be restored.", "Delete forever",
            onConfirm = { vm.deleteBin(list); sel = emptySet() }, onDismiss = { confirm = null },
        )
    }
}
