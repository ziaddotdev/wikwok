package com.ziadev.wikwok.app

import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ziadev.wikwok.R
import com.ziadev.wikwok.data.PackWithStickers
import com.ziadev.wikwok.data.StickerEntity
import com.ziadev.wikwok.media.WhatsAppStatus
import java.io.File

private const val MIN_STICKERS = 3

/**
 * The pack shelf. Each pack is one card: what it is, how full it is, and the one action that
 * matters (send to WhatsApp). Sticker thumbnails sit under it; tapping plays the sound,
 * holding offers to remove it.
 */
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
    var showCreate by remember { mutableStateOf(false) }
    var packToDelete by remember { mutableStateOf<PackWithStickers?>(null) }
    var stickerToDelete by remember { mutableStateOf<StickerEntity?>(null) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0),
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreate = true },
                containerColor = MaterialTheme.colorScheme.secondary,
                contentColor = MaterialTheme.colorScheme.onSecondary,
                modifier = Modifier.testTag("new_pack_fab"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.packs_new_pack))
            }
        },
    ) { inner ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp),
                contentPadding = PaddingValues(
                    start = Space.l,
                    end = Space.l,
                    top = Space.l,
                    bottom = 96.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(Space.m),
            ) {
                item {
                    Text(
                        text = stringResource(R.string.packs_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                if (whatsAppStatus.isInstalled && !whatsAppStatus.supportsSoundStickers) {
                    item {
                        SectionCard(title = stringResource(R.string.packs_export_old_wa_title)) {
                            Text(
                                text = stringResource(
                                    R.string.wa_status_old,
                                    whatsAppStatus.versionName.orEmpty(),
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (packs.isEmpty()) {
                    item {
                        SectionCard(title = stringResource(R.string.packs_empty_title)) {
                            Text(
                                text = stringResource(R.string.packs_empty_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(Space.m))
                            WikwokButton(
                                label = stringResource(R.string.home_add_starters),
                                onClick = onLoadStarters,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                items(packs, key = { it.pack.id }) { item ->
                    PackCard(
                        pack = item,
                        onExport = { onExportPack(item.pack.id) },
                        onDelete = { packToDelete = item },
                        onAddSticker = { onAddStickerToPack(item.pack.id) },
                        onPlayStickerSound = onPlayStickerSound,
                        onLongPressSticker = { stickerToDelete = it },
                    )
                }
            }
        }
    }

    if (showCreate) {
        CreatePackDialog(
            onDismiss = { showCreate = false },
            onCreate = { name, publisher, animated ->
                showCreate = false
                onCreatePack(name, publisher, animated)
            },
        )
    }

    packToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { packToDelete = null },
            title = { Text(stringResource(R.string.packs_delete_confirm)) },
            text = { Text(target.pack.name) },
            confirmButton = {
                TextButton(onClick = {
                    onDeletePack(target.pack.id)
                    packToDelete = null
                }) { Text(stringResource(R.string.packs_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { packToDelete = null }) {
                    Text(stringResource(R.string.packs_cancel))
                }
            },
        )
    }

    stickerToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { stickerToDelete = null },
            title = { Text(stringResource(R.string.packs_sticker_removed)) },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteSticker(target)
                    stickerToDelete = null
                }) { Text(stringResource(R.string.packs_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { stickerToDelete = null }) {
                    Text(stringResource(R.string.packs_cancel))
                }
            },
        )
    }
}

@Composable
private fun PackCard(
    pack: PackWithStickers,
    onExport: () -> Unit,
    onDelete: () -> Unit,
    onAddSticker: () -> Unit,
    onPlayStickerSound: (StickerEntity) -> Unit,
    onLongPressSticker: (StickerEntity) -> Unit,
) {
    val count = pack.stickers.size
    val ready = count >= MIN_STICKERS

    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PackThumb(pack)
            Spacer(Modifier.width(Space.m))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pack.pack.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = pack.pack.publisher,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.packs_delete),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(Space.m))

        DetailRow(
            label = stringResource(
                if (ready) R.string.packs_ready else R.string.packs_min_warning,
                if (ready) count else MIN_STICKERS - count,
            ),
            value = stringResource(R.string.packs_count_format, count),
        )

        if (pack.stickers.isNotEmpty()) {
            Spacer(Modifier.height(Space.m))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                items(pack.stickers, key = { it.id }) { sticker ->
                    StickerTile(
                        sticker = sticker,
                        onClick = { onPlayStickerSound(sticker) },
                        onLongClick = { onLongPressSticker(sticker) },
                    )
                }
            }
        }

        Spacer(Modifier.height(Space.m))

        Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            WikwokOutlinedButton(
                label = stringResource(R.string.packs_add_new_sticker),
                onClick = onAddSticker,
                modifier = Modifier.weight(1f),
            )
            WikwokButton(
                label = stringResource(R.string.packs_export_to_wa),
                onClick = onExport,
                icon = Icons.Rounded.Send,
                enabled = ready,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PackThumb(pack: PackWithStickers) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, pack.pack.id, pack.pack.imageDataVersion) {
        val file = File(context.filesDir, "packs/${pack.pack.id}/${pack.pack.trayIconFileName}")
        value = if (file.exists()) {
            BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
        } else {
            null
        }
    }
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = pack.pack.name.take(1).uppercase(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StickerTile(
    sticker: StickerEntity,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, sticker.packId, sticker.imageFileName) {
        val file = File(context.filesDir, "packs/${sticker.packId}/${sticker.imageFileName}")
        value = if (file.exists()) {
            BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
        } else {
            null
        }
    }
    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = sticker.accessibilityText.takeIf { it.isNotBlank() },
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .aspectRatio(1f),
            )
        }
        if (sticker.hasSound) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(2.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.secondary),
            ) {
                Icon(
                    Icons.Rounded.VolumeUp,
                    contentDescription = stringResource(R.string.packs_sound_badge),
                    tint = MaterialTheme.colorScheme.onSecondary,
                    modifier = Modifier
                        .padding(2.dp)
                        .size(12.dp),
                )
            }
        }
    }
}

@Composable
private fun CreatePackDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, publisher: String, animated: Boolean) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var publisher by remember { mutableStateOf("") }
    var animated by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.packs_new_pack)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.packs_pack_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = publisher,
                    onValueChange = { publisher = it },
                    label = { Text(stringResource(R.string.packs_publisher_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    FilterChip(
                        selected = animated,
                        onClick = { animated = true },
                        label = { Text(stringResource(R.string.packs_type_animated)) },
                    )
                    FilterChip(
                        selected = !animated,
                        onClick = { animated = false },
                        label = { Text(stringResource(R.string.packs_type_static)) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(name.trim(), publisher.trim(), animated) },
                enabled = name.isNotBlank() && publisher.isNotBlank(),
            ) { Text(stringResource(R.string.packs_create_action)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.packs_cancel)) }
        },
    )
}
