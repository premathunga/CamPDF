package com.campdf.app.ui

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.graphics.luminance
import com.campdf.app.UNSORTED
import com.campdf.app.Folder
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.campdf.app.AppViewModel
import com.campdf.app.DocItem
import com.campdf.app.R
import com.campdf.app.Screen
import java.text.DateFormat
import java.util.Date

@Composable
/**
 * v3.12 home (brand header, tools, the 5 newest documents + "See all") and, with [full], the All documents screen
 * (every document, sort, back button). Search and multi-select work on both.
 */
fun HomeScreen(vm: AppViewModel, full: Boolean = false) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var renameDoc by remember { mutableStateOf<DocItem?>(null) }
    var deleteDoc by remember { mutableStateOf<DocItem?>(null) }
    // v3.4 multi-select: long-press a document to start, tap to add / remove, then share or delete them together
    val selected = remember { mutableStateListOf<String>() }
    var deleteSelected by remember { mutableStateOf(false) }
    // v3.13 folders: move sheet, ZIP / one-PDF sheet, new folder
    var moveDocs by remember { mutableStateOf<List<DocItem>?>(null) }
    var bundleDocs by remember { mutableStateOf<List<DocItem>?>(null) }
    var newFolderOpen by remember { mutableStateOf(false) }
    val selecting = selected.isNotEmpty()
    BackHandler(enabled = selecting) { selected.clear() }
    fun toggle(doc: DocItem) {
        val k = doc.file.name
        if (k in selected) selected.remove(k) else selected.add(k)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) vm.importUris(uris)
    }

    val all = vm.sortedDocs(vm.docs)
    var sortMenu by remember { mutableStateOf(false) }
    // v3.5 tools: password lock (document chosen from the Tools row or from a document's menu)
    var lockDoc by remember { mutableStateOf<DocItem?>(null) }
    // v3.6: all tools (and the dialogs they need)
    val tools = rememberTools(vm, all)
    // v3.12: home shows the newest few; "See all" opens the full list. A search always looks through everything.
    val recent = remember(vm.docs) { vm.docs.sortedByDescending { it.modified }.take(RECENT_COUNT) }
    // v3.13: the folder chip filters All documents (a search looks through the chosen folder)
    val filter = vm.docFilter
    val inFolder = if (!full || filter == null) all else all.filter { (it.folder ?: UNSORTED) == filter }
    val list = when {
        !full -> recent
        query.isNotBlank() -> inFolder.filter { it.name.contains(query, ignoreCase = true) }
        // pinned documents first
        else -> inFolder.filter { it.pinned } + inFolder.filterNot { it.pinned }
    }
    val folderById = remember(vm.folders) { vm.folders.associateBy { it.id } }
    // v3.12: the search lives on the All documents screen; the home search button opens it with the keyboard up
    val searchFocus = remember { FocusRequester() }
    LaunchedEffect(full) {
        if (full && vm.focusDocSearch) {
            vm.focusDocSearch = false
            runCatching { searchFocus.requestFocus() }
        }
    }
    // forget selections of documents that no longer exist (deleted / renamed)
    LaunchedEffect(all) { val names = all.map { it.file.name }.toSet(); selected.retainAll { it in names } }
    val selectedDocs = all.filter { it.file.name in selected }

    Box(Modifier.fillMaxSize().background(c.background)) {
        if (!full) WaveBackdrop(230.dp)
        Column(Modifier.fillMaxSize()) {
            if (selecting) {
                // selection bar: close, "N selected", select all, share, delete
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selected.clear() }) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel), tint = c.onSurface) }
                    Text(
                        stringResource(R.string.n_selected, selected.size),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.onBackground,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        val keys = list.map { it.file.name }
                        if (keys.all { it in selected }) selected.removeAll(keys) else keys.forEach { if (it !in selected) selected.add(it) }
                    }) { Icon(Icons.Rounded.SelectAll, stringResource(R.string.select_all), tint = c.onSurface) }
                    // v3.13: pin / unpin (merge, share, move, ZIP and delete are in the bar at the bottom)
                    val allPinned = selectedDocs.isNotEmpty() && selectedDocs.all { it.pinned }
                    IconButton(onClick = { vm.setPinned(selectedDocs, !allPinned); selected.clear() }) {
                        Icon(if (allPinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin, stringResource(if (allPinned) R.string.unpin else R.string.pin), tint = c.onSurface)
                    }
                    // v3.8: print the selected documents (several are printed as one job)
                    IconButton(onClick = { vm.printDocs(selectedDocs) { f, name -> printPdf(ctx, f, name) } }) {
                        Icon(Icons.Rounded.Print, stringResource(R.string.tool_print), tint = c.onSurface)
                    }
                }
            } else if (full) {
                ScreenTopBar(stringResource(R.string.all_documents), onBack = { vm.onBack() }) {
                // v3.13: folders (manage, share a folder, recycle bin)
                IconButton(onClick = { vm.screen = Screen.Folders }) {
                    Icon(Icons.Rounded.FolderOpen, stringResource(R.string.folders), tint = c.onSurface)
                }
                // v3.4.3: sort the list by date / name / size (remembered)
                Box {
                    IconButton(onClick = { sortMenu = true }) {
                        Icon(Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.sort_by), tint = c.onSurface)
                    }
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        listOf(
                            R.string.sort_newest, R.string.sort_oldest, R.string.sort_name_az,
                            R.string.sort_name_za, R.string.sort_largest, R.string.sort_smallest
                        ).forEachIndexed { i, label ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(label),
                                        color = if (vm.sortMode == i) c.primary else c.onSurface,
                                        fontWeight = if (vm.sortMode == i) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                trailingIcon = {
                                    if (vm.sortMode == i) Icon(Icons.Rounded.Check, null, tint = c.primary)
                                },
                                onClick = { vm.updateSortMode(i); sortMenu = false }
                            )
                        }
                    }
                }
                }
            } else {
                // v3.12 brand header: logo + CamPDF, settings; then the page title and a short subtitle
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BrandMark(Modifier.weight(1f))
                    IconButton(
                        onClick = { vm.focusDocSearch = true; vm.screen = Screen.Documents },
                        modifier = Modifier.clip(CircleShape).background(c.surfaceContainerHigh.copy(alpha = 0.7f))
                    ) {
                        Icon(Icons.Rounded.Search, stringResource(R.string.search_hint), tint = c.onSurface)
                    }
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = { vm.screen = Screen.Settings },
                        modifier = Modifier.clip(CircleShape).background(c.surfaceContainerHigh.copy(alpha = 0.7f))
                    ) {
                        Icon(Icons.Rounded.Settings, stringResource(R.string.settings), tint = c.onSurface)
                    }
                }
                // v3.13.1: the app's promise instead of a title - files stay on this phone
                OfflineStatus(all.size)
            }
            if (full) OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = c.surfaceContainer,
                    unfocusedContainerColor = c.surfaceContainer,
                    unfocusedBorderColor = c.outlineVariant
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(searchFocus)
            )
            if (full) {
                FolderChips(vm, all) { newFolderOpen = true }
                // count + list / grid switch
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.n_docs, list.size), fontSize = 12.sp, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(c.surfaceContainerHigh).padding(3.dp)) {
                        listOf(false to Icons.Rounded.ViewAgenda, true to Icons.Rounded.GridView).forEach { (g, ic) ->
                            Box(
                                Modifier
                                    .size(34.dp, 28.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (vm.gridView == g) c.surfaceContainerHighest else Color.Transparent)
                                    .clickable { vm.updateGridView(g) },
                                contentAlignment = Alignment.Center
                            ) { Icon(ic, null, tint = if (vm.gridView == g) c.onSurface else c.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
                        }
                    }
                }
            }
            // v3.9: the tools scroll away with the list (before they stayed fixed and left little room for the
            // documents on small screens)
            LazyColumn(
                contentPadding = PaddingValues(top = 4.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (!selecting && !full) {
                    item(key = "tools") { ToolsGrid(tools) { vm.screen = Screen.Tools } }
                    // v3.13.1: folders on the home screen (tap one = All documents of that folder)
                    item(key = "folders") {
                        HomeFolderRow(vm, all, onNew = { newFolderOpen = true })
                    }
                }
                if (!full && all.isNotEmpty()) {
                    item(key = "recent") {
                        SectionHeader(
                            stringResource(R.string.recent_documents),
                            Icons.Rounded.History,
                            action = stringResource(R.string.see_all),
                            onAction = { query = ""; selected.clear(); vm.screen = Screen.Documents }
                        )
                    }
                }
                if (list.isEmpty()) {
                    item(key = "empty") {
                        Column(
                            Modifier.fillMaxWidth().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Rounded.Description, null, tint = c.onSurfaceVariant, modifier = Modifier.size(64.dp))
                            Spacer(Modifier.height(12.dp))
                            Text(
                                stringResource(if (all.isEmpty()) R.string.empty_title else R.string.no_results),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.onSurface
                            )
                            if (all.isEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    stringResource(R.string.empty_desc),
                                    color = c.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
                // v3.13: on All documents (newest first, no search) the list is grouped: Pinned, Today, This week...
                val grouped = full && query.isBlank() && vm.sortMode == 0
                val groups: List<Pair<Int?, List<DocItem>>> =
                    if (grouped) groupByAge(list) else listOf(null to list)
                for ((label, docsInGroup) in groups) {
                    if (label != null) item(key = "g$label") {
                        Text(
                            stringResource(label).uppercase(),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp,
                            color = c.onSurfaceVariant,
                            modifier = Modifier.padding(start = 22.dp, top = 6.dp)
                        )
                    }
                    if (full && vm.gridView) {
                        items(docsInGroup.chunked(2), key = { "r" + it[0].file.name }) { pair ->
                            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { doc ->
                                    DocTile(
                                        doc, Modifier.weight(1f), selecting, doc.file.name in selected,
                                        onOpen = { if (selecting) toggle(doc) else vm.openViewer(doc) },
                                        onToggle = { toggle(doc) }
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    } else {
                        items(docsInGroup, key = { it.file.name }) { doc ->
                            Box(Modifier.padding(horizontal = 16.dp)) {
                                DocRow(
                                    doc,
                                    selecting = selecting,
                                    isSelected = doc.file.name in selected,
                                    onToggle = { toggle(doc) },
                                    onOpen = { if (selecting) toggle(doc) else vm.openViewer(doc) },
                                    onEdit = { vm.editDoc(doc) },
                                    onShare = { sharePdf(ctx, vm, doc.file) },
                                    onLock = { lockDoc = doc },
                                    onPrint = { printPdf(ctx, doc.file, doc.name) },
                                    onRename = { renameDoc = doc },
                                    onDelete = { deleteDoc = doc },
                                    folder = if (!full || filter == null) doc.folder?.let { folderById[it] } else null,
                                    onMove = { moveDocs = listOf(doc) },
                                    onPin = { vm.setPinned(listOf(doc), !doc.pinned) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // v3.13: actions for the selected documents, in a bar floating at the bottom
        if (selecting) Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .shadow(12.dp, RoundedCornerShape(24.dp))
                .clip(RoundedCornerShape(24.dp))
                .background(c.surfaceContainerHigh)
                .border(1.dp, c.surfaceContainerHighest, RoundedCornerShape(24.dp))
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            SelAction(Icons.AutoMirrored.Rounded.DriveFileMove, stringResource(R.string.move), ToolColors.Blue) { moveDocs = selectedDocs }
            SelAction(Icons.Rounded.Archive, stringResource(R.string.zip), ToolColors.Violet) { bundleDocs = selectedDocs }
            if (selected.size >= 2) SelAction(Icons.Rounded.FileCopy, stringResource(R.string.tool_merge), ToolColors.Teal) {
                vm.mergeDocs(selectedDocs); selected.clear()
            }
            SelAction(Icons.Rounded.Share, stringResource(R.string.share), ToolColors.Sky) { sharePdfs(ctx, vm, selectedDocs.map { it.file }) }
            SelAction(Icons.Rounded.Delete, stringResource(R.string.delete), c.error) { deleteSelected = true }
        }

        // v3.12: the list fades out under the buttons instead of showing through between them
        if (!selecting) Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, c.background, c.background), 0f, 90f))
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PrimaryButton(
                stringResource(R.string.scan),
                Modifier.weight(1.2f).height(54.dp),
                icon = Icons.Rounded.CameraAlt,
                onClick = { vm.newDocFolder = if (full) filter?.takeIf { it != UNSORTED } else null; vm.startScan() }
            )
            SecondaryButton(
                stringResource(R.string.import_short),
                Modifier.weight(1f).height(54.dp),
                icon = Icons.Rounded.PhotoLibrary,
                onClick = { vm.newDocFolder = if (full) filter?.takeIf { it != UNSORTED } else null; picker.launch("image/*") }
            )
        }
    }

    renameDoc?.let { doc ->
        var text by remember(doc.file.name) { mutableStateOf(doc.name) }
        AlertDialog(
            onDismissRequest = { renameDoc = null },
            title = { Text(stringResource(R.string.rename)) },
            text = {
                OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    if (text.isNotBlank()) vm.renameDoc(doc, text)
                    renameDoc = null
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { renameDoc = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (deleteSelected) {
        val n = selectedDocs.size
        AlertDialog(
            onDismissRequest = { deleteSelected = false },
            title = { Text(stringResource(R.string.delete_docs_title, n)) },
            text = { Text(stringResource(R.string.delete_docs_msg, n)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteDocs(selectedDocs)
                    selected.clear()
                    deleteSelected = false
                }) { Text(stringResource(R.string.delete), color = c.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteSelected = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    LockPdfHost(vm, lockDoc) { lockDoc = null }

    moveDocs?.let { docs -> MoveSheet(vm, docs) { moveDocs = null; selected.clear() } }
    bundleDocs?.let { docs ->
        val title = if (full && filter != null && filter != UNSORTED) folderById[filter]?.name ?: "CamPDF" else "CamPDF"
        BundleSheet(vm, docs, title) { bundleDocs = null }
    }
    if (newFolderOpen) FolderEditDialog(null, onDismiss = { newFolderOpen = false }) { n, col, ic ->
        newFolderOpen = false
        vm.createFolder(n, col, ic)
    }

    deleteDoc?.let { doc ->
        AlertDialog(
            onDismissRequest = { deleteDoc = null },
            title = { Text(stringResource(R.string.delete_doc_title)) },
            text = { Text(stringResource(R.string.delete_doc_msg, doc.name)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteDoc(doc)
                    deleteDoc = null
                }) { Text(stringResource(R.string.delete), color = c.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteDoc = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun DocRow(
    doc: DocItem,
    selecting: Boolean,
    isSelected: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onLock: () -> Unit,
    onPrint: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    folder: Folder? = null,
    onMove: () -> Unit = {},
    onPin: () -> Unit = {}
) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val thumb by rememberFileImage(doc.thumb, 240)
    var menu by remember { mutableStateOf(false) }
    val date = remember(doc.modified, folder == null) {
        // v3.12: short date ("Nov 21") so the line fits; the year only for older documents
        val d = Date(doc.modified)
        val cal = java.util.Calendar.getInstance()
        val thisYear = cal.get(java.util.Calendar.YEAR)
        cal.time = d
        val skeleton = if (cal.get(java.util.Calendar.YEAR) == thisYear) "MMMd" else "MMMdyyyy"
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), skeleton)
        java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault()).format(d) +
            // v3.13.1: with a folder tag the line is short of room - the time is in the document details
            if (folder == null) " • " + DateFormat.getTimeInstance(DateFormat.SHORT).format(d) else ""
    }
    val meta = date + " • " + Formatter.formatShortFileSize(ctx, doc.size)

    AppCard(Modifier.fillMaxWidth(), onClick = onOpen, onLongClick = onToggle, selected = isSelected) {
        Row(Modifier.padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(46.dp, 60.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                val t = thumb
                if (t != null) {
                    Image(t, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    Icon(Icons.Rounded.PictureAsPdf, null, tint = c.onSurfaceVariant)
                }
                if (doc.pages > 1) {
                    Text(
                        "${doc.pages}",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .clip(RoundedCornerShape(topStart = 6.dp))
                            .background(c.primary)
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    (if (doc.pinned) "📌 " else "") + doc.name,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = c.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                // date • time • size on one line (the page count is the badge on the thumbnail); v3.13 folder tag
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (folder != null) {
                        Box(Modifier.weight(1f, fill = false)) { FolderTag(folder) }
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        meta,
                        color = c.onSurfaceVariant,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            // v3.8: the checkbox is always there - tap it to select (no need to know about long-press)
            // v3.13.1: smaller and lighter until something is selected (the name gets the room)
            IconButton(onClick = onToggle, modifier = Modifier.size(36.dp)) {
                Icon(
                    if (isSelected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                    stringResource(R.string.select),
                    tint = when {
                        isSelected -> c.primary
                        selecting -> c.onSurfaceVariant
                        else -> c.onSurfaceVariant.copy(alpha = 0.45f)
                    },
                    modifier = Modifier.size(if (isSelected || selecting) 24.dp else 20.dp)
                )
            }
            if (!selecting) Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_options), tint = c.onSurfaceVariant) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.share)) },
                        leadingIcon = { Icon(Icons.Rounded.Share, null) },
                        onClick = { menu = false; onShare() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.lock_title)) },
                        leadingIcon = { Icon(Icons.Rounded.Lock, null) },
                        onClick = { menu = false; onLock() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.tool_print)) },
                        leadingIcon = { Icon(Icons.Rounded.Print, null) },
                        onClick = { menu = false; onPrint() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.edit_pages)) },
                        leadingIcon = { Icon(Icons.Rounded.Description, null) },
                        onClick = { menu = false; onEdit() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.move_to_folder)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, null) },
                        onClick = { menu = false; onMove() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(if (doc.pinned) R.string.unpin else R.string.pin)) },
                        leadingIcon = { Icon(if (doc.pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin, null) },
                        onClick = { menu = false; onPin() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.rename)) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                        onClick = { menu = false; onRename() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete), color = c.error) },
                        leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = c.error) },
                        onClick = { menu = false; onDelete() }
                    )
                }
            }
        }
    }
}

private const val RECENT_COUNT = 5

/** v3.13 Pinned, Today, This week, This month, Older (list already newest first, pinned first). */
private fun groupByAge(list: List<DocItem>): List<Pair<Int?, List<DocItem>>> {
    val cal = java.util.Calendar.getInstance()
    cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0)
    val today = cal.timeInMillis
    val week = today - 6L * 24 * 60 * 60 * 1000
    val month = today - 29L * 24 * 60 * 60 * 1000
    val out = LinkedHashMap<Int, MutableList<DocItem>>()
    for (d in list) {
        val g = when {
            d.pinned -> R.string.grp_pinned
            d.modified >= today -> R.string.grp_today
            d.modified >= week -> R.string.grp_week
            d.modified >= month -> R.string.grp_month
            else -> R.string.grp_older
        }
        out.getOrPut(g) { ArrayList() }.add(d)
    }
    return out.map { (k, v) -> k to v }
}

/** v3.13 one action of the selection bar: tinted icon square + label. */
@Composable
private fun SelAction(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}

/** v3.13 grid view: a big page preview with the name under it. */
@Composable
private fun DocTile(doc: DocItem, modifier: Modifier, selecting: Boolean, isSelected: Boolean, onOpen: () -> Unit, onToggle: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val thumb by rememberFileImage(doc.thumb, 360)
    AppCard(modifier, onClick = onOpen, onLongClick = onToggle, selected = isSelected) {
        Column(Modifier.padding(8.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(0.78f).clip(RoundedCornerShape(14.dp)).background(Color.White)) {
                val t = thumb
                if (t != null) Image(t, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(Icons.Rounded.PictureAsPdf, null, tint = c.onSurfaceVariant, modifier = Modifier.align(Alignment.Center))
                if (doc.pages > 1) Text(
                    "${doc.pages}",
                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 7.dp, vertical = 2.dp)
                )
                if (doc.pinned) Text("📌", fontSize = 14.sp, modifier = Modifier.align(Alignment.TopStart).padding(6.dp))
                if (selecting || isSelected) Icon(
                    if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
                    tint = if (isSelected) c.primary else Color.Gray,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape).background(Color.White)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(doc.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val d = remember(doc.modified) { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(doc.modified)) }
            Text(d + " · " + android.text.format.Formatter.formatShortFileSize(LocalContext.current, doc.size), fontSize = 11.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** v3.13.1 home: "● Offline · only on this phone · 24 docs" (green), in place of a page title. */
@Composable
private fun OfflineStatus(count: Int) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val green = Color(0xFF34D399)
    val bg = if (dark) Color(0xFF0F2A1F) else Color(0xFFE6F7EE)
    val border = if (dark) Color(0xFF1C4A36) else Color(0xFFB7E4CB)
    val text = if (dark) Color(0xFFC8F3DF) else Color(0xFF14532D)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(17.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(17.dp).clip(CircleShape).background(green.copy(alpha = 0.2f)))
            Box(Modifier.size(9.dp).clip(CircleShape).background(green))
        }
        Spacer(Modifier.width(10.dp))
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = if (dark) Color.White else text)) { append(stringResource(R.string.status_offline)) }
                append(" · ")
                append(stringResource(R.string.status_local, count))
            },
            color = text,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
