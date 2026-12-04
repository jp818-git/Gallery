@file:OptIn(ExperimentalMaterial3Api::class)

package com.gallery.offline.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.gallery.offline.Dest
import com.gallery.offline.GalleryViewModel

@Composable
private fun Header(text: String) =
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(16.dp, 20.dp, 16.dp, 4.dp))

/** A settings row that expands/collapses on click to reveal [content]. */
@Composable
private fun ExpandableRow(icon: ImageVector, title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Column(Modifier.animateContentSize()) {
        ListItem(
            modifier = Modifier.clickable { open = !open },
            leadingContent = { Icon(icon, null) },
            headlineContent = { Text(title) },
            supportingContent = { Text(subtitle) },
            trailingContent = { Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, if (open) "Collapse" else "Expand") },
        )
        if (open) Column(Modifier.padding(start = 56.dp, end = 16.dp, bottom = 12.dp)) { content() }
    }
}

@Composable
fun SettingsScreen(vm: GalleryViewModel, activity: FragmentActivity) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::addTree) }
    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }, navigationIcon = { BackButton(vm::pop) }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            Header("Folders")
            ExpandableRow(
                Icons.Default.CreateNewFolder, "Add folder",
                if (vm.trees.isEmpty()) "No folders selected" else "${vm.trees.size} folder(s) selected",
            ) {
                Text("Gallery only shows media inside folders you select (subfolders included).",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { picker.launch(null) }, modifier = Modifier.padding(vertical = 8.dp)) { Text("Choose folder") }
                vm.trees.forEach { t ->
                    ListItem(
                        leadingContent = {
                            if (t.available) Icon(Icons.Default.Folder, null)
                            else Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error)
                        },
                        headlineContent = { Text(t.name) },
                        supportingContent = { Text(if (t.available) "Included recursively" else "Unavailable: access revoked or storage not mounted") },
                        trailingContent = { IconButton(onClick = { vm.removeTree(t.uri) }) { Icon(Icons.Default.Close, "Remove ${t.name}") } },
                    )
                }
            }
            HorizontalDivider()
            Header("Appearance")
            listOf("System default", "Light", "Dark").forEachIndexed { i, label ->
                ListItem(
                    modifier = Modifier.clickable { vm.setTheme(i) },
                    headlineContent = { Text(label) },
                    leadingContent = { RadioButton(selected = vm.themeMode == i, onClick = { vm.setTheme(i) }) },
                )
            }
            HorizontalDivider()
            Header("Recycle Bin")
            ListItem(
                headlineContent = { Text("Enable Recycle Bin") },
                supportingContent = { Text("Deleted pictures and videos go to the bin instead of being erased, and are removed automatically after 30 days.") },
                trailingContent = { Switch(checked = vm.recycleEnabled, onCheckedChange = { vm.setRecycle(it) }) },
            )
            ListItem(
                modifier = Modifier.clickable { vm.push(Dest.Bin) },
                leadingContent = { Icon(Icons.Default.Delete, null) },
                headlineContent = { Text("Open Recycle Bin") },
                supportingContent = { Text("${vm.binItems.size} item(s)") },
            )
            HorizontalDivider()
            Header("Secure Folder")
            ListItem(
                modifier = Modifier.clickable { vm.push(Dest.Secure) },
                leadingContent = { Icon(Icons.Default.Lock, null) },
                headlineContent = { Text(if (vm.hasPin) "Open Secure Folder" else "Set up Secure Folder") },
                supportingContent = { Text("Encrypted, PIN-protected storage for pictures") },
            )
            val bioOk = biometricAvailable(activity)
            ListItem(
                headlineContent = { Text("Unlock with biometrics") },
                supportingContent = { Text(if (bioOk) "Optional. PIN always works." else "No enrolled biometrics available") },
                trailingContent = { Switch(checked = vm.biometric && bioOk, onCheckedChange = { vm.setBiometricEnabled(it) }, enabled = bioOk && vm.hasPin) },
            )
            HorizontalDivider()
            Header("About")
            ExpandableRow(Icons.Default.Info, "About Gallery", "Version 1.0") {
                Text("Vibe coded by JP.", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Gallery has no ads, no analytics and no cloud services, and it collects no data. It only reads the folders you choose.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}
