package com.campdf.app.ui

import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.campdf.app.AppViewModel
import com.campdf.app.DocItem
import com.campdf.app.Folder
import com.campdf.app.R
import com.campdf.app.Screen
import com.campdf.app.Trash
import com.campdf.app.TrashItem
import com.campdf.app.UNSORTED
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

/** v3.13 folder colours and icons (stored as indices in the library file). */
object FolderStyle {
    val colors = listOf(ToolColors.Blue, ToolColors.Green, ToolColors.Amber, ToolColors.Coral, ToolColors.Violet, ToolColors.Teal, ToolColors.Slate)
    val icons: List<ImageVector> = listOf(
        Icons.Rounded.Folder, Icons.Rounded.Description, Icons.Rounded.Badge, Icons.Rounded.School,
        Icons.Rounded.Receipt, Icons.Rounded.Home, Icons.Rounded.Gavel, Icons.Rounded.AccountBalance
    )
    fun color(f: Folder?): Color = if (f == null) ToolColors.Slate else colors[f.color.mod(colors.size)]
    fun icon(f: Folder?): ImageVector = if (f == null) Icons.Rounded.Inbox else icons[f.icon.mod(icons.size)]
}

/** Tinted rounded square with the folder's icon (null = Unsorted). */
@Composable
fun FolderBadge(folder: Folder?, size: Dp = 40.dp) {
    val col = FolderStyle.color(folder)
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(col.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(FolderStyle.icon(folder), null, tint = col, modifier = Modifier.size(size * 0.52f))
    }
}

/** Small "folder" label shown on a document row when all folders are listed. */
@Composable
fun FolderTag(folder: Folder) {
    val col = FolderStyle.color(folder)
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).background(col.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(FolderStyle.icon(folder), null, tint = col, modifier = Modifier.size(11.dp))
        Spacer(Modifier.width(3.dp))
        Text(folder.name, color = col, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** All · Letters 12 · ID copies 5 · Unsorted 2 · + Folder  (filters All documents). */
@Composable
fun FolderChips(vm: AppViewModel, all: List<DocItem>, onAdd: () -> Unit) {
    val counts = remember(all) { all.groupingBy { it.folder ?: UNSORTED }.eachCount() }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "all") { Chip(stringResource(R.string.all), all.size, null, vm.docFilter == null) { vm.docFilter = null } }
        items(vm.folders, key = { it.id }) { f ->
            Chip(f.name, counts[f.id] ?: 0, FolderStyle.color(f), vm.docFilter == f.id) { vm.docFilter = f.id }
        }
        val unsorted = counts[UNSORTED] ?: 0
        if (vm.folders.isNotEmpty() && unsorted > 0) {
            item(key = "unsorted") { Chip(stringResource(R.string.unsorted), unsorted, ToolColors.Slate, vm.docFilter == UNSORTED) { vm.docFilter = UNSORTED } }
        }
        item(key = "add") {
            val c = MaterialTheme.colorScheme
            Row(
                Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .border(1.dp, c.primary.copy(alpha = 0.6f), RoundedCornerShape(17.dp))
                    .clickable(onClick = onAdd)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Add, null, tint = c.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.folder), color = c.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }
    }
}

/**
 * v3.13.1 home screen folder row: [folder icon] (Folders screen) · Letters 12 · ID copies 5 · + Folder.
 * A folder chip opens All documents showing that folder.
 */
@Composable
fun HomeFolderRow(vm: AppViewModel, all: List<DocItem>, onNew: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val counts = remember(all) { all.groupingBy { it.folder ?: UNSORTED }.eachCount() }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "open") {
            Box(
                Modifier
                    .size(44.dp, 34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .background(c.surfaceContainer)
                    .border(1.dp, c.outlineVariant, RoundedCornerShape(17.dp))
                    .clickable { vm.screen = Screen.Folders },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Folder, stringResource(R.string.folders), tint = c.onSurfaceVariant, modifier = Modifier.size(19.dp)) }
        }
        items(vm.folders, key = { it.id }) { f ->
            Chip(f.name, counts[f.id] ?: 0, FolderStyle.color(f), false) { vm.docFilter = f.id; vm.screen = Screen.Documents }
        }
        item(key = "add") {
            Row(
                Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .border(1.dp, c.primary.copy(alpha = 0.6f), RoundedCornerShape(17.dp))
                    .clickable(onClick = onNew)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Add, null, tint = c.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(if (vm.folders.isEmpty()) R.string.new_folder else R.string.folder), color = c.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun Chip(label: String, count: Int, dot: Color?, on: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(if (on) c.primary else c.surfaceContainer)
            .border(1.dp, if (on) c.primary else c.outlineVariant, RoundedCornerShape(17.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dot != null) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (on) Color.White else dot))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = if (on) c.onPrimary else c.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
        Spacer(Modifier.width(5.dp))
        Text("$count", color = if (on) c.onPrimary.copy(alpha = 0.8f) else c.onSurfaceVariant, fontSize = 11.sp)
    }
}

/** Name + colour + icon for a new folder or to edit one. */
@Composable
fun FolderEditDialog(initial: Folder?, onDismiss: () -> Unit, onSave: (String, Int, Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var color by remember { mutableIntStateOf(initial?.color ?: 0) }
    var icon by remember { mutableIntStateOf(initial?.icon ?: 0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.new_folder else R.string.edit_folder)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(30) },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.folder_name_hint)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(14.dp))
                Text(stringResource(R.string.folder_colour), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FolderStyle.colors.forEachIndexed { i, col ->
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(col)
                                .then(if (i == color) Modifier.border(3.dp, c.onSurface, CircleShape) else Modifier)
                                .clickable { color = i },
                            contentAlignment = Alignment.Center
                        ) { if (i == color) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(stringResource(R.string.folder_icon), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                val col = FolderStyle.colors[color]
                FolderStyle.icons.chunked(4).forEachIndexed { row, chunk ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                        chunk.forEachIndexed { k, ic ->
                            val i = row * 4 + k
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (i == icon) col.copy(alpha = 0.22f) else c.surfaceContainerHigh)
                                    .then(if (i == icon) Modifier.border(2.dp, col, RoundedCornerShape(12.dp)) else Modifier)
                                    .clickable { icon = i },
                                contentAlignment = Alignment.Center
                            ) { Icon(ic, null, tint = if (i == icon) col else c.onSurfaceVariant, modifier = Modifier.size(22.dp)) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.trim(), color, icon) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

/** "Move N documents to": a folder, Unsorted, or a new folder (made and filled in one step). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveSheet(vm: AppViewModel, docs: List<DocItem>, onDone: () -> Unit) {
    val c = MaterialTheme.colorScheme
    var newOpen by remember { mutableStateOf(false) }
    val current = docs.map { it.folder }.distinct().singleOrNull()
    val counts = remember(vm.docs) { vm.docs.groupingBy { it.folder ?: UNSORTED }.eachCount() }
    ModalBottomSheet(onDismissRequest = onDone, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
            Text(stringResource(R.string.move_n_to, docs.size), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.onSurface)
            Spacer(Modifier.height(8.dp))
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                vm.folders.forEach { f ->
                    PickRow(f, f.name, stringResource(R.string.n_docs, counts[f.id] ?: 0), current == f.id) { vm.moveDocs(docs, f.id); onDone() }
                }
                PickRow(null, stringResource(R.string.unsorted), stringResource(R.string.n_docs, counts[UNSORTED] ?: 0), current == null && docs.isNotEmpty()) {
                    vm.moveDocs(docs, null); onDone()
                }
            }
            Spacer(Modifier.height(10.dp))
            PrimaryButton(stringResource(R.string.new_folder), Modifier.fillMaxWidth().height(52.dp), icon = Icons.Rounded.CreateNewFolder) { newOpen = true }
        }
    }
    if (newOpen) FolderEditDialog(null, onDismiss = { newOpen = false }) { name, col, ic ->
        newOpen = false
        vm.createFolder(name, col, ic, docs)
        onDone()
    }
}

@Composable
private fun PickRow(folder: Folder?, title: String, sub: String, on: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 9.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FolderBadge(folder, 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 12.sp, color = c.onSurfaceVariant)
        }
        if (on) Icon(Icons.Rounded.Check, null, tint = c.primary)
    }
}

/**
 * Share / save several documents (a folder or a selection) as one ZIP or one PDF, optionally smaller and with
 * a password on every PDF. Everything is made on the phone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BundleSheet(vm: AppViewModel, docs: List<DocItem>, title: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var asZip by remember { mutableStateOf(true) }
    var smaller by remember { mutableStateOf(false) }
    var lock by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<File?>(null) }
    fun saveTo(uri: android.net.Uri?) {
        val f = pending ?: return
        pending = null
        if (uri == null) return
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openOutputStream(uri)!!.use { out -> f.inputStream().use { it.copyTo(out) } } }.isSuccess
            }
            Toast.makeText(ctx, ctx.getString(if (ok) R.string.saved_ok else R.string.error_generic), Toast.LENGTH_SHORT).show()
        }
    }
    val zipSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { saveTo(it) }
    val pdfSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { saveTo(it) }
    val total = docs.sumOf { it.size }
    val pwOk = !lock || password.length >= 4
    fun go(save: Boolean) {
        vm.makeBundle(docs, title, asZip, smaller, if (lock) password else null) { f ->
            if (save) {
                pending = f
                if (f.name.endsWith(".zip")) zipSaver.launch(f.name) else pdfSaver.launch(f.name)
            } else {
                shareFile(ctx, vm, f, if (f.name.endsWith(".zip")) "application/zip" else "application/pdf")
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(c.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.Archive, null, tint = c.primary) }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(R.string.n_docs, docs.size) + " · " + Formatter.formatShortFileSize(ctx, total),
                        fontSize = 12.sp, color = c.onSurfaceVariant
                    )
                }
            }
            SheetLabel(stringResource(R.string.share_as))
            OptionRow(Icons.Rounded.Archive, stringResource(R.string.as_zip), stringResource(R.string.as_zip_d, docs.size), asZip) { asZip = true }
            OptionRow(Icons.Rounded.PictureAsPdf, stringResource(R.string.as_one_pdf), stringResource(R.string.as_one_pdf_d), !asZip) { asZip = false }
            SheetLabel(stringResource(R.string.options))
            SwitchOption(Icons.Rounded.UnfoldLess, stringResource(R.string.make_smaller), stringResource(R.string.make_smaller_d), smaller) { smaller = it }
            SwitchOption(Icons.Rounded.Lock, stringResource(R.string.pw_every_pdf), stringResource(R.string.pw_every_pdf_d), lock) { lock = it }
            if (lock) {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it.take(64) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.password)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    supportingText = { Text(stringResource(R.string.pw_min4)) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(stringResource(R.string.save_short), Modifier.weight(1f).height(52.dp), icon = Icons.Rounded.SaveAlt, enabled = pwOk) { go(true) }
                PrimaryButton(stringResource(R.string.share), Modifier.weight(1.3f).height(52.dp), icon = Icons.Rounded.Share, enabled = pwOk) { go(false) }
            }
        }
    }
}

@Composable
private fun SheetLabel(text: String) {
    Text(
        text.uppercase(),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun OptionRow(icon: ImageVector, title: String, sub: String, on: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = c.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = c.onSurface)
            Text(sub, fontSize = 12.sp, color = c.onSurfaceVariant)
        }
        Box(
            Modifier.size(22.dp).clip(CircleShape).border(if (on) 7.dp else 2.dp, if (on) c.primary else c.onSurfaceVariant, CircleShape)
        )
    }
}

@Composable
private fun SwitchOption(icon: ImageVector, title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = c.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = c.onSurface)
            Text(sub, fontSize = 12.sp, color = c.onSurfaceVariant)
        }
        Switch(checked = on, onCheckedChange = onChange)
    }
}

// ---------------------------------------------------------------------------------------------------------------

/** Folders: storage by folder, folder cards (open / edit / share as ZIP / delete), new folder, recycle bin. */
@Composable
fun FoldersScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    var newOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Folder?>(null) }
    var deleting by remember { mutableStateOf<Folder?>(null) }
    var sharing by remember { mutableStateOf<Pair<String, List<DocItem>>?>(null) }
    LaunchedEffect(Unit) { vm.loadTrash() }
    val docs = vm.docs
    val byFolder = remember(docs) { docs.groupBy { it.folder ?: UNSORTED } }
    val total = docs.sumOf { it.size }
    fun open(id: String?) { vm.docFilter = id; vm.screen = Screen.Documents }

    Column(Modifier.fillMaxSize().background(c.background)) {
        ScreenTopBar(stringResource(R.string.folders), onBack = { vm.onBack() }) {
            IconButton(onClick = { newOpen = true }) { Icon(Icons.Rounded.CreateNewFolder, stringResource(R.string.new_folder), tint = c.onSurface) }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f).navigationBarsPadding()
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "storage") {
                AppCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row {
                            Text(stringResource(R.string.n_docs, docs.size), fontWeight = FontWeight.Bold, color = c.onSurface, modifier = Modifier.weight(1f))
                            Text(stringResource(R.string.on_this_phone, Formatter.formatShortFileSize(ctx, total)), fontSize = 13.sp, color = c.onSurfaceVariant)
                        }
                        if (total > 0) {
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(c.surfaceContainerHigh)) {
                                (vm.folders.map { it.id to FolderStyle.color(it) } + (UNSORTED to ToolColors.Slate)).forEach { (id, col) ->
                                    val s = byFolder[id]?.sumOf { it.size } ?: 0L
                                    if (s > 0) Box(Modifier.weight(s.toFloat()).fillMaxSize().background(col))
                                }
                            }
                        }
                    }
                }
            }
            items(vm.folders, key = { it.id }) { f ->
                val list = byFolder[f.id].orEmpty()
                FolderCard(f, f.name, list.size, list.sumOf { it.size }, onOpen = { open(f.id) },
                    onEdit = { editing = f }, onShare = { if (list.isNotEmpty()) sharing = f.name to list },
                    onDelete = { deleting = f })
            }
            val unsorted = byFolder[UNSORTED].orEmpty()
            if (unsorted.isNotEmpty() || vm.folders.isEmpty()) item(key = "unsorted") {
                FolderCard(null, stringResource(R.string.unsorted), unsorted.size, unsorted.sumOf { it.size },
                    onOpen = { open(if (vm.folders.isEmpty()) null else UNSORTED) },
                    onShare = { if (unsorted.isNotEmpty()) sharing = ctx.getString(R.string.unsorted) to unsorted })
            }
            item(key = "new") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(118.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .border(1.5.dp, c.primary.copy(alpha = 0.5f), RoundedCornerShape(24.dp))
                        .clickable { newOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.Add, null, tint = c.primary)
                        Text(stringResource(R.string.new_folder), color = c.primary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "bin") {
                AppCard(Modifier.fillMaxWidth(), onClick = { vm.screen = Screen.Trash }) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Delete, null, tint = c.onSurfaceVariant)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.recycle_bin), fontWeight = FontWeight.SemiBold, color = c.onSurface)
                            Text(stringResource(R.string.bin_sub, vm.trashItems.size, Trash.KEEP_DAYS), fontSize = 12.sp, color = c.onSurfaceVariant)
                        }
                        Text("›", fontSize = 22.sp, color = c.onSurfaceVariant)
                    }
                }
            }
        }
    }

    if (newOpen) FolderEditDialog(null, onDismiss = { newOpen = false }) { n, col, ic -> newOpen = false; vm.createFolder(n, col, ic) }
    editing?.let { f -> FolderEditDialog(f, onDismiss = { editing = null }) { n, col, ic -> editing = null; vm.editFolder(f.id, n, col, ic) } }
    sharing?.let { (title, list) -> BundleSheet(vm, list, title) { sharing = null } }
    deleting?.let { f ->
        val n = byFolder[f.id]?.size ?: 0
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_folder_title, f.name)) },
            text = { Text(if (n == 0) stringResource(R.string.delete_folder_empty) else stringResource(R.string.delete_folder_msg, n)) },
            confirmButton = {
                Row {
                    if (n > 0) TextButton(onClick = { deleting = null; vm.deleteFolder(f.id, deleteDocs = true) }) {
                        Text(stringResource(R.string.delete_with_docs), color = c.error)
                    }
                    TextButton(onClick = { deleting = null; vm.deleteFolder(f.id, deleteDocs = false) }) {
                        Text(stringResource(if (n > 0) R.string.keep_docs else R.string.delete))
                    }
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
private fun FolderCard(
    folder: Folder?, name: String, count: Int, size: Long,
    onOpen: () -> Unit, onEdit: (() -> Unit)? = null, onShare: () -> Unit, onDelete: (() -> Unit)? = null
) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    AppCard(Modifier.fillMaxWidth().height(118.dp), onClick = onOpen) {
        Column(Modifier.fillMaxSize().padding(start = 14.dp, top = 12.dp, end = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                FolderBadge(folder, 40.dp)
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_options), tint = c.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (onEdit != null) DropdownMenuItem(
                            text = { Text(stringResource(R.string.edit_folder)) },
                            leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                            onClick = { menu = false; onEdit() }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.share_folder)) },
                            leadingIcon = { Icon(Icons.Rounded.Archive, null) },
                            enabled = count > 0,
                            onClick = { menu = false; onShare() }
                        )
                        if (onDelete != null) DropdownMenuItem(
                            text = { Text(stringResource(R.string.delete), color = c.error) },
                            leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = c.error) },
                            onClick = { menu = false; onDelete() }
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text(name, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.n_docs, count) + " · " + Formatter.formatShortFileSize(ctx, size),
                fontSize = 11.5.sp, color = c.onSurfaceVariant, maxLines = 1
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------

/** Recycle bin: restore or delete for good; everything older than 30 days goes by itself. */
@Composable
fun TrashScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmOne by remember { mutableStateOf<TrashItem?>(null) }
    LaunchedEffect(Unit) { vm.loadTrash() }
    val binItems = vm.trashItems

    Column(Modifier.fillMaxSize().background(c.background)) {
        ScreenTopBar(stringResource(R.string.recycle_bin), onBack = { vm.onBack() }) {
            if (binItems.isNotEmpty()) TextButton(onClick = { confirmEmpty = true }) { Text(stringResource(R.string.empty_bin), color = c.error) }
        }
        Text(
            stringResource(R.string.bin_info, Trash.KEEP_DAYS),
            fontSize = 13.sp,
            color = c.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )
        if (binItems.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.Delete, null, tint = c.onSurfaceVariant, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.bin_empty), color = c.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f).navigationBarsPadding()
        ) {
            items(binItems, key = { it.file.name }) { t ->
                val thumb by rememberFileImage(t.thumb, 200)
                val deletedOn = remember(t.deletedAt) { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(t.deletedAt)) }
                AppCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(42.dp, 56.dp).clip(RoundedCornerShape(8.dp)).background(Color.White)) {
                            val t = thumb
                            if (t != null) Image(t, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.name, fontWeight = FontWeight.SemiBold, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                deletedOn + " · " + stringResource(R.string.days_left, vm.repo.trash.daysLeft(t)) + " · " + Formatter.formatShortFileSize(ctx, t.size),
                                fontSize = 11.5.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { vm.restoreFromBin(listOf(t)) }) { Icon(Icons.Rounded.Restore, stringResource(R.string.restore), tint = c.primary) }
                        IconButton(onClick = { confirmOne = t }) { Icon(Icons.Rounded.DeleteForever, stringResource(R.string.delete_forever), tint = c.error) }
                    }
                }
            }
        }
    }

    if (confirmEmpty) AlertDialog(
        onDismissRequest = { confirmEmpty = false },
        title = { Text(stringResource(R.string.empty_bin_title)) },
        text = { Text(stringResource(R.string.empty_bin_msg, binItems.size)) },
        confirmButton = { TextButton(onClick = { confirmEmpty = false; vm.emptyBin() }) { Text(stringResource(R.string.delete_forever), color = c.error) } },
        dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text(stringResource(R.string.cancel)) } }
    )
    confirmOne?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmOne = null },
            title = { Text(stringResource(R.string.delete_forever)) },
            text = { Text(stringResource(R.string.delete_forever_msg, item.name)) },
            confirmButton = { TextButton(onClick = { confirmOne = null; vm.deleteForever(listOf(item)) }) { Text(stringResource(R.string.delete), color = c.error) } },
            dismissButton = { TextButton(onClick = { confirmOne = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}
