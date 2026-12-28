package com.ziadev.wikwok.ui.screens

import android.content.Context
import android.graphics.BitmapFactory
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.ziadev.wikwok.R
import com.ziadev.wikwok.data.PackWithStickers
import com.ziadev.wikwok.data.StickerEntity
import com.ziadev.wikwok.media.WhatsAppStatus
import com.ziadev.wikwok.ui.components.CheckerboardBox
import com.ziadev.wikwok.ui.components.WhatsAppStatusBanner
import com.ziadev.wikwok.ui.theme.WikwokTheme
import com.ziadev.wikwok.validation.WhatsAppSpecs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun PacksScreen(
    packs: List<PackWithStickers>,
    whatsAppStatus: WhatsAppStatus,
    onCreatePack: (name: String, publisher: String, isAnimated: Boolean) -> Unit,
    onDeletePack: (packId: String) -> Unit,
    onDeleteSticker: (StickerEntity) -> Unit,
    onPlayStickerSound: (StickerEntity) -> Unit,
    onExportPack: (packId: String) -> Unit,
    onLoadStarters: () -> Unit,
    onAddStickerToPack: (packId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<PackWithStickers?>(null) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = MaterialTheme.colorScheme.secondary,
                contentColor = MaterialTheme.colorScheme.onSecondary,
                modifier = Modifier.testTag("new_pack_fab"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.packs_new_pack))
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.packs_title),
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        )
                        FilledTonalButton(
                            onClick = onLoadStarters,
                            modifier = Modifier.testTag("packs_load_starters_button"),
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.home_add_starters))
                        }
                    }
                }

                item { WhatsAppStatusBanner(status = whatsAppStatus) }

                if (packs.isEmpty()) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(22.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(stringResource(R.string.packs_empty_title), style = MaterialTheme.typography.titleMedium)
                                Text(
                                    stringResource(R.string.packs_empty_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    items(packs, key = { it.pack.id }) { pws ->
                        PackCard(
                            pws = pws,
                            onDeletePack = { deleteCandidate = pws },
                            onDeleteSticker = onDeleteSticker,
                            onPlayStickerSound = onPlayStickerSound,
                            onExportPack = { onExportPack(pws.pack.id) },
                            onAddSticker = { onAddStickerToPack(pws.pack.id) },
                        )
                    }
                }

                item { Spacer(Modifier.height(72.dp)) }
            }
        }
    }

    if (showCreateDialog) {
        CreatePackDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name, publisher, animated ->
                onCreatePack(name, publisher, animated)
                showCreateDialog = false
            },
        )
    }

    deleteCandidate?.let { pws ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text(stringResource(R.string.packs_delete)) },
            text = { Text(stringResource(R.string.packs_delete_confirm, pws.pack.name)) },
            confirmButton = {
                Button(onClick = {
                    onDeletePack(pws.pack.id)
                    deleteCandidate = null
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) {
                    Text(stringResource(R.string.packs_cancel))
                }
            },
        )
    }
}

@Composable
private fun PackCard(
    pws: PackWithStickers,
    onDeletePack: () -> Unit,
    onDeleteSticker: (StickerEntity) -> Unit,
    onPlayStickerSound: (StickerEntity) -> Unit,
    onExportPack: () -> Unit,
    onAddSticker: () -> Unit,
) {
    val context = LocalContext.current
    val count = pws.stickers.size
    val soundCount = pws.stickers.count { it.hasSound }
    val meetsMin = count >= WhatsAppSpecs.MIN_PACK_STICKERS
    val remaining = (WhatsAppSpecs.MIN_PACK_STICKERS - count).coerceAtLeast(0)

    val trayBmp by produceState<android.graphics.Bitmap?>(initialValue = null, pws.pack.id, pws.pack.imageDataVersion) {
        value = withContext(Dispatchers.IO) {
            val f = File(context.filesDir, "packs/${pws.pack.id}/${pws.pack.trayIconFileName}")
            if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp)),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(22.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CheckerboardBox(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                    cellSize = 7.dp,
                ) {
                    if (trayBmp != null) {
                        Image(
                            bitmap = trayBmp!!.asImageBitmap(),
                            contentDescription = stringResource(R.string.packs_tray_icon),
                            modifier = Modifier.fillMaxSize().padding(4.dp),
                            contentScale = ContentScale.Fit,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = pws.pack.name,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = stringResource(if (pws.pack.isAnimated) R.string.packs_type_animated else R.string.packs_type_static),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = "${pws.pack.publisher} • ${stringResource(R.string.packs_count_format, count)} • ${stringResource(R.string.packs_with_sound_format, soundCount)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDeletePack) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.packs_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Progress bar toward 30 max / 3 min indicator
            LinearProgressIndicator(
                progress = { (count / WhatsAppSpecs.MAX_PACK_STICKERS.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
                color = if (meetsMin) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )

            // Sticker grid (3 per row)
            val sorted = pws.stickers.sortedBy { it.position }
            val rows = sorted.chunked(3)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowItems.forEach { st ->
                            StickerTile(
                                context = context,
                                sticker = st,
                                onPlay = { onPlayStickerSound(st) },
                                onDelete = { onDeleteSticker(st) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(3 - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            if (!meetsMin) {
                Text(
                    text = stringResource(R.string.packs_min_warning, remaining),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Text(
                        text = stringResource(R.string.packs_ready),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onAddSticker,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.packs_add_new_sticker), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = onExportPack,
                    enabled = meetsMin,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("export_pack_button"),
                ) {
                    Icon(Icons.Rounded.Send, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    // "Add to WhatsApp" does not fit beside the icon at half the row width, and
                    // ellipsising a primary action to "Add to Wh..." is the worst place to cut a
                    // label. It wraps at a word boundary instead, which also survives the longer
                    // Arabic string.
                    Text(
                        stringResource(R.string.packs_export_to_wa),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun StickerTile(
    context: Context,
    sticker: StickerEntity,
    onPlay: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val file = remember(sticker.packId, sticker.imageFileName) {
        File(context.filesDir, "packs/${sticker.packId}/${sticker.imageFileName}")
    }
    val starterDrawable = when (sticker.imageFileName) {
        "starter_1.webp" -> R.drawable.img_starter_coffee
        "starter_2.webp" -> R.drawable.img_starter_mic
        "starter_3.webp" -> R.drawable.img_starter_cat
        else -> null
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            .clickable(onClick = onPlay)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        CheckerboardBox(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp)),
            cellSize = 8.dp,
        ) {
            if (starterDrawable != null && sticker.isStarter) {
                Image(
                    painter = painterResource(starterDrawable),
                    contentDescription = sticker.emojis,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(4.dp),
                )
            } else {
                AsyncImage(
                    model = file,
                    contentDescription = sticker.emojis,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(2.dp),
                )
            }
            if (sticker.hasSound) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.packs_sound_badge),
                        tint = MaterialTheme.colorScheme.onSecondary,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Icon(
                    if (sticker.hasSound) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                    contentDescription = null,
                    modifier = Modifier.size(11.dp),
                    tint = if (sticker.hasSound) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "${sticker.imageByteSize / 1000}KB",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.delete),
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CreatePackDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, publisher: String, isAnimated: Boolean) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var publisher by remember { mutableStateOf("") }
    var isAnimated by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.packs_new_pack)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.packs_pack_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("pack_name_input"),
                )
                OutlinedTextField(
                    value = publisher,
                    onValueChange = { publisher = it },
                    label = { Text(stringResource(R.string.packs_publisher_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("pack_publisher_input"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isAnimated,
                        onClick = { isAnimated = true },
                        label = { Text(stringResource(R.string.packs_type_animated)) },
                    )
                    FilterChip(
                        selected = !isAnimated,
                        onClick = { isAnimated = false },
                        label = { Text(stringResource(R.string.packs_type_static)) },
                    )
                }
                Text(
                    text = stringResource(R.string.packs_mixed_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, publisher, isAnimated) },
                modifier = Modifier.testTag("create_pack_confirm_button"),
            ) {
                Text(stringResource(R.string.packs_create_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.packs_cancel)) }
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun PacksScreenPreview() {
    WikwokTheme {
        PacksScreen(
            packs = emptyList(),
            whatsAppStatus = WhatsAppStatus(true, "com.whatsapp", "2.26.50.0", true),
            onCreatePack = { _, _, _ -> },
            onDeletePack = {},
            onDeleteSticker = {},
            onPlayStickerSound = {},
            onExportPack = {},
            onLoadStarters = {},
            onAddStickerToPack = {},
        )
    }
}
