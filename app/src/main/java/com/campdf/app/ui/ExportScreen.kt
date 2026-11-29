package com.campdf.app.ui

import android.text.format.DateFormat
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.rotate
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

/**
 * v3.11 "PDF created" screen; v3.12.2 layout from the user's design: tilted check tile, title + "ready to use",
 * a compact document card (thumbnail, name, pages / size / time, round rename button), a segmented quality
 * control, three equal tiles (Save / Open / Lock) and one large Share button. App colours unchanged.
 * Open shows the PDF in CamPDF's own viewer (the file does not leave the app).
 */
@Composable
fun ExportScreen(vm: AppViewModel) {
    val doc = vm.exported ?: return
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var lockOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    LockPdfHost(vm, if (lockOpen) doc else null) { lockOpen = false }

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        ctx.contentResolver.openOutputStream(uri)!!.use { out -> doc.file.inputStream().use { it.copyTo(out) } }
                    }.isSuccess
                }
                Toast.makeText(ctx, ctx.getString(if (ok) R.string.saved_ok else R.string.error_generic), Toast.LENGTH_SHORT).show()
            }
        }
    }

    Box(Modifier.fillMaxSize().background(c.background)) {
        WaveBackdrop(220.dp)
        Column(Modifier.fillMaxSize()) {
            // top row: back to the pages (left), Done (right)
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { vm.onBack() },
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(c.surfaceContainer)
                        .border(1.dp, c.outlineVariant, CircleShape)
                ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), tint = c.onSurface) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { vm.finish() }) {
                    Text(stringResource(R.string.done), fontWeight = FontWeight.Bold, fontSize = 17.sp, color = c.primary)
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(8.dp))
                SuccessBadge()
                Spacer(Modifier.height(18.dp))
                Text(
                    stringResource(R.string.pdf_created_ok),
                    fontSize = 25.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = c.onBackground,
                    textAlign = TextAlign.Center,
                    letterSpacing = (-0.3).sp
                )
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.export_ready), fontSize = 14.sp, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(20.dp))

                DocCard(doc, onRename = { renameOpen = true })
                Spacer(Modifier.height(14.dp))
                QualitySegments(vm.exportQuality) { vm.changeQuality(it) }
                Spacer(Modifier.height(14.dp))

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionTile(Icons.Rounded.SaveAlt, stringResource(R.string.save_short), ToolColors.Sky, Modifier.weight(1f)) {
                        saver.launch(vm.repo.sanitize(doc.name) + ".pdf")
                    }
                    ActionTile(Icons.AutoMirrored.Rounded.MenuBook, stringResource(R.string.open), ToolColors.Violet, Modifier.weight(1f)) { vm.viewExported() }
                    ActionTile(Icons.Rounded.Lock, stringResource(R.string.lock_short), ToolColors.Green, Modifier.weight(1f)) { lockOpen = true }
                }
                Spacer(Modifier.height(14.dp))
                ShareButton { sharePdf(ctx, vm, doc.file) }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (renameOpen) RenameDialog(doc.name, onDismiss = { renameOpen = false }) { n ->
        renameOpen = false
        if (n.isNotBlank() && n != doc.name) vm.renameExported(n)
    }
}

/** Rounded, slightly tilted check tile in the theme colour with a soft glow under it. */
@Composable
private fun SuccessBadge() {
    val c = MaterialTheme.colorScheme
    Box(Modifier.size(118.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                Brush.radialGradient(listOf(c.primary.copy(alpha = 0.35f), Color.Transparent), center.copy(y = center.y + 10f), size.minDimension / 2f),
                size.minDimension / 2f,
                center.copy(y = center.y + 10f)
            )
        }
        Box(
            Modifier
                .size(84.dp)
                .rotate(-6f)
                .clip(RoundedCornerShape(26.dp))
                .background(Brush.linearGradient(listOf(c.primary.copy(alpha = 0.85f), c.primaryContainer), Offset(0f, 0f), Offset(240f, 240f))),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(46.dp).rotate(6f))
        }
    }
}

@Composable
private fun DocCard(doc: DocItem, onRename: () -> Unit) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val thumb by rememberFileImage(doc.thumb, 300)
    AppCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(58.dp, 74.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White)
                    .border(1.dp, c.outlineVariant, RoundedCornerShape(12.dp))
            ) {
                val t = thumb
                if (t != null) Image(t, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(Icons.Rounded.PictureAsPdf, null, tint = c.onSurfaceVariant, modifier = Modifier.align(Alignment.Center))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                // v3.13.1: tap the name to rename (the default is "CamPDF <date> <time>")
                Text(
                    doc.name + ".pdf",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = c.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(onClick = onRename)
                )
                Spacer(Modifier.height(4.dp))
                val pages = if (doc.pages == 1) stringResource(R.string.page_one) else stringResource(R.string.pages_many, doc.pages)
                Text(
                    pages + " · " + Formatter.formatShortFileSize(ctx, doc.size) + " · " + DateFormat.getTimeFormat(ctx).format(Date(doc.modified)),
                    fontSize = 13.sp,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = onRename,
                modifier = Modifier.size(44.dp).clip(CircleShape).border(1.dp, c.outlineVariant, CircleShape)
            ) {
                Icon(Icons.Rounded.Edit, stringResource(R.string.rename), tint = c.onSurface, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** High / Balanced / Compact as one segmented control (the chosen one is a raised white / card tile). */
@Composable
private fun QualitySegments(selected: Int, onPick: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    // the chosen segment is raised: white on the light theme, a lighter card on the dark theme
    val raised = if (c.background.luminance() < 0.5f) c.surfaceContainerHighest else c.surfaceContainerLowest
    val items = listOf(
        R.string.quality_high to R.string.q_high_sub,
        R.string.quality_bal to R.string.q_bal_sub,
        R.string.quality_compact to R.string.q_compact_sub
    )
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(c.surfaceContainerHigh)
            .padding(5.dp)
    ) {
        items.forEachIndexed { i, (title, sub) ->
            val on = i == selected
            Column(
                Modifier
                    .weight(1f)
                    .then(if (on) Modifier.shadow(3.dp, RoundedCornerShape(15.dp)) else Modifier)
                    .clip(RoundedCornerShape(15.dp))
                    .background(if (on) raised else Color.Transparent)
                    .then(if (on) Modifier.border(1.dp, c.primary.copy(alpha = 0.35f), RoundedCornerShape(15.dp)) else Modifier)
                    .clickable { onPick(i) }
                    .padding(vertical = 9.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    stringResource(title),
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = if (on) c.onSurface else c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    stringResource(sub),
                    fontSize = 11.sp,
                    color = if (on) c.onSurface.copy(alpha = 0.8f) else c.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Card tile: tinted icon square on top, label under it. */
@Composable
private fun ActionTile(icon: ImageVector, label: String, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .clip(shape)
            .background(c.surfaceContainer)
            .border(1.dp, c.outlineVariant, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(tint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            label,
            color = c.onSurface,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Large Share button: theme-colour gradient with a soft glow. */
@Composable
private fun ShareButton(onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .height(60.dp)
            .shadow(14.dp, shape, ambientColor = c.primary, spotColor = c.primary)
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(c.primary, c.primaryContainer)))
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.share_pdf), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Spacer(Modifier.width(8.dp))
        Icon(Icons.Rounded.NorthEast, null, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(80) },
                label = { Text(stringResource(R.string.file_name)) },
                singleLine = true
            )
        },
        confirmButton = { TextButton(onClick = { onOk(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}
