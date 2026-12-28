package com.ziadev.wikwok.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ziadev.wikwok.R

/** What the studio screen needs to draw itself. No ViewModel, no side effects. */
data class StudioUiState(
    val packName: String = "",
    val stickerCount: Int = 0,
    val minStickers: Int = 3,
    val whatsAppInstalled: Boolean = true,
    val whatsAppVersion: String = "",
    val whatsAppSupportsSound: Boolean = true,
)

/**
 * The first screen. Three ways in, in the order people actually use them: a video, a picture,
 * a voice note. Nothing else on this screen competes with them.
 */
@Composable
fun StudioScreen(
    state: StudioUiState,
    onPickVideo: () -> Unit,
    onPickImage: () -> Unit,
    onRecordAudio: () -> Unit,
    onOpenPacks: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            // Bottom room so the last card can scroll clear of the navigation bar instead of
            // ending against it.
            .padding(start = Space.l, end = Space.l, bottom = Space.xxl),
        // A little tighter than the other screens on purpose: this is the first screen he opens,
        // and the whole of it has to sit above the navigation bar without a scroll.
        verticalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Spacer(Modifier.height(Space.s))
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = stringResource(R.string.home_hero_title),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        StartCard(
            title = stringResource(R.string.home_pick_video),
            icon = Icons.Rounded.Movie,
            onClick = onPickVideo,
        )
        StartCard(
            title = stringResource(R.string.home_pick_image),
            icon = Icons.Rounded.Image,
            onClick = onPickImage,
        )
        StartCard(
            title = stringResource(R.string.home_record_first),
            icon = Icons.Rounded.Mic,
            onClick = onRecordAudio,
        )

        SectionCard(title = stringResource(R.string.home_current_pack)) {
            DetailRow(
                label = state.packName.ifBlank { stringResource(R.string.home_current_pack) },
                value = stringResource(R.string.packs_count_format, state.stickerCount),
            )
            Spacer(Modifier.height(Space.s))
            Text(
                text = if (state.stickerCount >= state.minStickers) {
                    stringResource(R.string.packs_ready)
                } else {
                    stringResource(R.string.packs_min_warning, (state.minStickers - state.stickerCount).coerceAtLeast(0))
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Space.m))
            WikwokOutlinedButton(
                label = stringResource(R.string.nav_packs),
                icon = Icons.Rounded.Collections,
                onClick = onOpenPacks,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (!state.whatsAppSupportsSound) {
            SectionCard {
                Text(
                    text = stringResource(R.string.wa_status_old, state.whatsAppVersion),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        Spacer(Modifier.height(Space.xl))
    }
}

@Composable
private fun StartCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    // One label, one target. The title used to appear twice, once as a row and once as the
    // button under it, which read as two different things that did the same thing.
    SectionCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.width(Space.m))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
