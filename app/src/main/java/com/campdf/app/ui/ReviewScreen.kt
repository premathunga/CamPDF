package com.campdf.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Add
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.VerticalSplit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import kotlin.math.roundToInt
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.campdf.app.AppViewModel
import com.campdf.app.FilterMode
import com.campdf.app.PageItem
import com.campdf.app.R

@Composable
fun ReviewScreen(vm: AppViewModel) {
    val c = MaterialTheme.colorScheme
    val pages = vm.pages
    val sel = vm.selected.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val page = pages.getOrNull(sel)
    val preview by rememberPageImage(page, 1400)
    var filterOpen by remember { mutableStateOf(false) }
    var sizeOpen by remember { mutableStateOf(false) }
    // v3.4.1: page index waiting for the "delete page?" confirmation (from the X on a thumbnail or the toolbar)
    var confirmDelete by remember { mutableStateOf(-1) }

    Box(Modifier.fillMaxSize().background(c.background)) {
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.review_title), onBack = { vm.onBack() }) {
            Pill(stringResource(R.string.page_x_of_y, sel + 1, pages.size))
        }

        val idKind = vm.idKind
        if (idKind != null) {
            // v3.5 / v3.7: what the ID copy PDF will look like
            val base = stringResource(
                when {
                    idKind.fullPage -> R.string.id_banner_cert
                    idKind.sides == 1 -> R.string.id_banner_passport
                    else -> R.string.id_banner
                }
            )
            val wm = vm.idWatermark
            Text(
                if (wm != null) base + "\n" + stringResource(R.string.id_banner_wm, wm) else base,
                color = c.onPrimaryContainer,
                fontSize = 12.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.primaryContainer)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .cornerBrackets(c.primary)
                .padding(6.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(c.surfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            val im = preview
            if (im != null) {
                Image(im, null, Modifier.fillMaxSize().padding(12.dp), contentScale = ContentScale.Fit)
            } else {
                CircularProgressIndicator()
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(pages, key = { _, p -> p.id }) { index, p ->
                Thumb(p, index, index == sel, onDelete = { vm.selected = index; confirmDelete = index }) { vm.selected = index }
            }
            item {
                Box(
                    Modifier
                        .size(64.dp, 86.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.primary.copy(alpha = 0.10f))
                        .border(1.5.dp, c.primary.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        .clickable { vm.startScan() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Add, stringResource(R.string.add_page), tint = c.primary, modifier = Modifier.size(28.dp))
                }
            }
        }

        if (page != null && page.colorHint && page.filter == FilterMode.MAGIC) {
            // v3.20: a ticket / photo / certificate got the document filter - one tap keeps it in colour
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.primaryContainer)
                    .padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.colour_hint), color = c.onPrimaryContainer, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.setFilter(FilterMode.LIGHTEN) }) { Text(stringResource(R.string.colour_hint_yes)) }
                TextButton(onClick = { vm.dismissColorHint() }) { Text(stringResource(R.string.colour_hint_no)) }
            }
        }
        if (filterOpen && page != null && pages.size > 1) {
            // v3.4.3: one tap gives all pages the filter chosen for this page
            TextButton(
                onClick = { vm.applyFilterToAll() },
                enabled = pages.any { it.filter != page.filter },
                modifier = Modifier.padding(start = 12.dp)
            ) {
                Icon(Icons.Rounded.DoneAll, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.apply_filter_all, filterLabel(page.filter), pages.size))
            }
        }
        if (filterOpen && page != null) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(FilterMode.values().toList()) { mode ->
                    FilterThumb(page, mode, page.filter == mode) { vm.setFilter(mode) }
                }
            }
        }
        if (filterOpen && page != null && page.filter == FilterMode.MAGIC) {
            MagicStrength(page.id, page.magicLevel) { vm.setMagicLevel(it) }
        }
        if (sizeOpen && page != null && !vm.idMode) {
            ItemSize(page.sizeMm) { vm.setSizeMm(it) }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp)
        ) {
            ToolButton(Icons.Rounded.AddAPhoto, stringResource(R.string.add_page)) { vm.startScan() }
            ToolButton(Icons.Rounded.RotateRight, stringResource(R.string.rotate)) { vm.rotateSelected() }
            ToolButton(Icons.Rounded.Crop, stringResource(R.string.crop)) { vm.editCrop() }
            ToolButton(
                Icons.Rounded.AutoFixHigh,
                stringResource(R.string.filter),
                tint = if (filterOpen) c.primary else c.onSurface
            ) { filterOpen = !filterOpen; if (filterOpen) sizeOpen = false }
            if (!vm.idMode) {
                // v3.19: full page, or a ticket / tag / photo placed on A4 at a chosen size
                ToolButton(
                    Icons.Rounded.PhotoSizeSelectLarge,
                    stringResource(R.string.size_on_a4),
                    tint = if (sizeOpen) c.primary else c.onSurface
                ) { sizeOpen = !sizeOpen; if (sizeOpen) filterOpen = false }
            }
            ToolButton(Icons.Rounded.Delete, stringResource(R.string.delete), tint = c.error) { if (page != null) confirmDelete = sel }
            ToolButton(Icons.Rounded.Edit, stringResource(R.string.sign)) { vm.openSign() }
            // v3.10 Book mode: a photographed two-page spread -> two pages
            ToolButton(Icons.Rounded.VerticalSplit, stringResource(R.string.split)) { vm.splitSelected() }
            if (page != null && page.stamps.isNotEmpty()) {
                ToolButton(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.remove_signature)) { vm.undoSignature() }
            }
            ToolButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.move_left), enabled = sel > 0) { vm.moveSelected(-1) }
            ToolButton(
                Icons.AutoMirrored.Rounded.ArrowForward,
                stringResource(R.string.move_right),
                enabled = sel < pages.size - 1
            ) { vm.moveSelected(1) }
        }

        PrimaryButton(
            if (vm.editingDoc != null) stringResource(R.string.save_changes) else stringResource(R.string.create_pdf, pages.size),
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            icon = Icons.Rounded.PictureAsPdf,
            enabled = pages.isNotEmpty()
        ) { vm.createPdf() }
    }
    }

    if (confirmDelete >= 0) {
        val n = confirmDelete + 1
        val last = pages.size <= 1
        AlertDialog(
            onDismissRequest = { confirmDelete = -1 },
            title = { Text(stringResource(R.string.delete_page_title, n)) },
            text = { Text(stringResource(if (last) R.string.delete_last_page_msg else R.string.delete_page_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    if (confirmDelete in pages.indices) {
                        vm.selected = confirmDelete
                        vm.deleteSelected()
                    }
                    confirmDelete = -1
                }) { Text(stringResource(R.string.delete), color = c.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = -1 }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (vm.showDiscard) {
        AlertDialog(
            onDismissRequest = { vm.showDiscard = false },
            title = { Text(stringResource(R.string.discard_title)) },
            text = { Text(stringResource(R.string.discard_msg)) },
            confirmButton = {
                TextButton(onClick = { vm.finish() }) { Text(stringResource(R.string.discard), color = c.error) }
            },
            dismissButton = {
                TextButton(onClick = { vm.showDiscard = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun filterLabel(mode: FilterMode): String = stringResource(
    when (mode) {
        FilterMode.ORIGINAL -> R.string.filter_original
        FilterMode.LIGHTEN -> R.string.filter_lighten
        FilterMode.ENHANCE -> R.string.filter_enhance
        FilterMode.NO_SHADOW -> R.string.filter_noshadow
        FilterMode.BW -> R.string.filter_bw
        FilterMode.MAGIC -> R.string.filter_magic
    }
)

/**
 * v3.19: how the page goes into the PDF - filling the page (documents) or as an item on A4 with its long side in cm
 * (tickets, tags, photos, cards). A photo shows no real size; the app guesses, the user picks.
 */
@Composable
private fun ItemSize(sizeMm: Float, onChange: (Float) -> Unit) {
    val presets = listOf(0f, 86f, 120f, 152f, 180f, 230f)
    val opts = if (sizeMm > 0f && presets.none { kotlin.math.abs(it - sizeMm) < 1f }) presets + sizeMm else presets
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(opts.sorted()) { mm ->
            FilterChip(
                selected = kotlin.math.abs(mm - sizeMm) < 1f,
                onClick = { onChange(mm) },
                label = {
                    Text(
                        if (mm == 0f) stringResource(R.string.size_full_page)
                        else stringResource(R.string.size_cm, String.format(java.util.Locale.US, "%.1f", mm / 10f).removeSuffix(".0"))
                    )
                }
            )
        }
    }
}

/**
 * v3.16 Magic strength: 5 steps, lighter (-2) .. Auto (0) .. stronger (+2). The page is re-rendered only when the
 * finger is lifted (a full-size Magic pass takes about a second), the thumb follows the finger meanwhile.
 */
@Composable
private fun MagicStrength(pageId: Long, level: Int, onChange: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    var pos by remember(pageId, level) { mutableStateOf(level.toFloat()) }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.magic_lighter), fontSize = 12.sp, color = c.onSurfaceVariant)
        Slider(
            value = pos,
            onValueChange = { pos = it },
            onValueChangeFinished = { onChange(pos.roundToInt()) },
            valueRange = -2f..2f,
            steps = 3,
            colors = SliderDefaults.colors(activeTrackColor = c.primary.copy(alpha = 0.35f), inactiveTrackColor = c.primary.copy(alpha = 0.35f)),
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
        )
        Text(stringResource(R.string.magic_stronger), fontSize = 12.sp, color = c.onSurfaceVariant)
        TextButton(onClick = { pos = 0f; onChange(0) }, enabled = level != 0) {
            Text(stringResource(R.string.magic_auto), fontSize = 12.sp)
        }
    }
}

@Composable
private fun FilterThumb(page: PageItem, mode: FilterMode, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val img by rememberPageImage(page.copy(filter = mode), 200)
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(64.dp, 84.dp)
                .clip(shape)
                .background(c.surfaceContainerHigh)
                .border(if (selected) 2.dp else 1.dp, if (selected) c.primary else c.outlineVariant, shape)
        ) {
            val im = img
            if (im != null) Image(im, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            filterLabel(mode),
            fontSize = 11.sp,
            color = if (selected) c.primary else c.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun Thumb(page: PageItem, index: Int, selected: Boolean, onDelete: () -> Unit, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val img by rememberPageImage(page, 220)
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .size(64.dp, 86.dp)
            .clip(shape)
            .background(c.surfaceContainerHigh)
            .border(if (selected) 2.dp else 1.dp, if (selected) c.primary else c.outlineVariant, shape)
            .clickable(onClick = onClick)
    ) {
        val im = img
        if (im != null) Image(im, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Text(
            "${index + 1}",
            color = androidx.compose.ui.graphics.Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(4.dp)
                .clip(CircleShape)
                .background(if (selected) c.primary else androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.6f))
                .padding(horizontal = 7.dp, vertical = 2.dp)
        )
        // v3.12: a check mark shows the chosen page (the new design)
        if (selected) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(c.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Check, null, tint = c.onPrimary, modifier = Modifier.size(14.dp))
            }
        }
        // v3.4.1: small X in the top-right corner of the selected page = delete this page (asks first)
        if (selected) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(30.dp)
                    .clickable(onClick = onDelete)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(c.error),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Close, stringResource(R.string.delete), tint = c.onError, modifier = Modifier.size(15.dp))
            }
        }
    }
}

/** v3.12: blue corner brackets around the page preview, like a scanner's frame. */
private fun Modifier.cornerBrackets(color: Color): Modifier = drawWithContent {
    drawContent()
    val len = 26.dp.toPx()
    val sw = 3.5.dp.toPx()
    val h = sw / 2
    val w = size.width
    val ht = size.height
    val st = Stroke(width = sw, cap = StrokeCap.Round)
    fun corner(x: Float, y: Float, dx: Float, dy: Float) {
        val p = Path().apply { moveTo(x, y + dy * len); lineTo(x, y); lineTo(x + dx * len, y) }
        drawPath(p, color, style = st)
    }
    corner(h, h, 1f, 1f)
    corner(w - h, h, -1f, 1f)
    corner(h, ht - h, 1f, -1f)
    corner(w - h, ht - h, -1f, -1f)
}
