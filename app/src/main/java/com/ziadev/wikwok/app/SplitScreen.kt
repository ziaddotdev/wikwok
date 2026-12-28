package com.ziadev.wikwok.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ziadev.wikwok.R
import com.ziadev.wikwok.ui.state.SplitPlan
import com.ziadev.wikwok.ui.state.SplitSegment

/**
 * A clip too long for one sticker becomes several, one after another, so the whole clip survives.
 * He sees how many before anything is encoded, and can drop any of them.
 */
@Composable
fun SplitScreen(
    plan: SplitPlan,
    onToggleSegment: (Int) -> Unit,
    onCommit: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = Space.l, end = Space.l, bottom = Space.xxl),
        verticalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Spacer(Modifier.height(Space.s))
        Text(
            text = stringResource(R.string.split_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = stringResource(
                R.string.split_body,
                formatClock(plan.totalMs),
                plan.segments.size,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        plan.segments.forEach { segment ->
            SegmentRow(
                segment = segment,
                enabled = !plan.isWorking,
                onToggle = { onToggleSegment(segment.index) },
            )
        }

        if (plan.isWorking) {
            Spacer(Modifier.height(Space.s))
            Text(
                text = stringResource(
                    R.string.split_working,
                    (plan.workingIndex + 1).coerceAtMost(plan.keptCount.coerceAtLeast(1)),
                    plan.keptCount.coerceAtLeast(1),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Space.s))
            LinearProgressIndicator(
                progress = { plan.progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(Space.s))
        WikwokButton(
            label = stringResource(R.string.split_action, plan.keptCount),
            onClick = onCommit,
            modifier = Modifier.fillMaxWidth(),
            enabled = !plan.isWorking && plan.keptCount > 0,
        )
        WikwokOutlinedButton(
            label = stringResource(R.string.split_cancel),
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth(),
            enabled = !plan.isWorking,
        )
    }
}

@Composable
private fun SegmentRow(
    segment: SplitSegment,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val thumb = segment.thumb
            if (thumb != null) {
                Image(
                    bitmap = thumb.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
            }
            Spacer(Modifier.width(Space.m))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.split_segment_number, segment.index + 1),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = "${formatClock(segment.startMs)} – ${formatClock(segment.endMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(Space.s))
            WikwokOutlinedButton(
                label = stringResource(if (segment.keep) R.string.split_drop else R.string.split_keep),
                onClick = onToggle,
                enabled = enabled,
            )
        }
    }
}

/** m:ss, the way a phone shows a clip length. */
internal fun formatClock(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}
