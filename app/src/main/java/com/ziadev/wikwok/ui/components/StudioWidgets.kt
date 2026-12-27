package com.ziadev.wikwok.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ziadev.wikwok.R
import com.ziadev.wikwok.media.WhatsAppStatus
import com.ziadev.wikwok.ui.theme.StudioCheckerAltDark
import com.ziadev.wikwok.ui.theme.StudioCheckerAltLight
import com.ziadev.wikwok.ui.theme.StudioCheckerDark
import com.ziadev.wikwok.ui.theme.StudioCheckerLight
import com.ziadev.wikwok.ui.theme.StudioSuccess
import com.ziadev.wikwok.ui.theme.StudioSuccessDark
import com.ziadev.wikwok.validation.WhatsAppSpecs
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Draws a crisp subtle transparency checkerboard so users can visually confirm transparent WebP backgrounds.
 */
@Composable
fun CheckerboardBox(
    modifier: Modifier = Modifier,
    cellSize: Dp = 10.dp,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable BoxScope.() -> Unit,
) {
    val c1 = if (darkTheme) StudioCheckerDark else StudioCheckerLight
    val c2 = if (darkTheme) StudioCheckerAltDark else StudioCheckerAltLight
    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = cellSize.toPx().coerceAtLeast(4f)
            val cols = ceil(size.width / step).toInt()
            val rows = ceil(size.height / step).toInt()
            drawRect(c1)
            for (r in 0..rows) {
                for (c in 0..cols) {
                    if ((r + c) % 2 == 1) {
                        drawRect(
                            color = c2,
                            topLeft = Offset(c * step, r * step),
                            size = Size(step, step),
                        )
                    }
                }
            }
        }
        content()
    }
}

/**
 * Compact numeric readout badge used in the editor metrics row and pack cards.
 */
@Composable
fun MetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    isWarning: Boolean = false,
    isOk: Boolean = false,
) {
    val container = when {
        isWarning -> MaterialTheme.colorScheme.errorContainer
        isOk -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val content = when {
        isWarning -> MaterialTheme.colorScheme.onErrorContainer
        isOk -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        modifier = modifier,
        color = container,
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = content.copy(alpha = 0.78f),
                maxLines = 1,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = content,
                maxLines = 1,
            )
        }
    }
}

/**
 * Displays honest WhatsApp sound sticker compatibility based on the installed version.
 */
@Composable
fun WhatsAppStatusBanner(
    status: WhatsAppStatus,
    modifier: Modifier = Modifier,
    darkTheme: Boolean = isSystemInDarkTheme(),
) {
    val (bg, fg, icon, text) = when {
        !status.isInstalled -> Quad(
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Rounded.Info,
            stringResource(R.string.wa_status_missing),
        )
        status.supportsSoundStickers -> Quad(
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
            if (darkTheme) StudioSuccessDark else StudioSuccess,
            Icons.Rounded.CheckCircle,
            stringResource(R.string.wa_status_ok, status.versionName.orEmpty()),
        )
        else -> Quad(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Rounded.WarningAmber,
            stringResource(R.string.wa_status_old, status.versionName.orEmpty()),
        )
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = bg,
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
            Text(text = text, style = MaterialTheme.typography.bodySmall, color = fg)
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

/**
 * Real filmstrip + audio waveform timeline with draggable start/end trim handles,
 * a visual 10-second ceiling window, and a draggable playhead.
 */
@Composable
fun FilmstripWaveformTimeline(
    filmstrip: List<Bitmap>,
    waveform: List<Float>,
    totalDurationMs: Long,
    startMs: Long,
    endMs: Long,
    playheadMs: Long,
    onTrimChange: (newStartMs: Long, newEndMs: Long) -> Unit,
    onScrub: (timeMs: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val safeTotal = totalDurationMs.coerceAtLeast(1_000L)
    val cdWaveform = stringResource(R.string.cd_waveform)
    val primary = MaterialTheme.colorScheme.primary
    val accent = MaterialTheme.colorScheme.secondary
    val waveColor = MaterialTheme.colorScheme.tertiary
    val dimMask = Color.Black.copy(alpha = 0.50f)

    var widthPx = 1f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Filmstrip + Trim Overlay + Playhead
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .clip(RoundedCornerShape(10.dp))
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(safeTotal, startMs, endMs) {
                    detectHorizontalDragGestures { change, dragAmount ->
                        change.consume()
                        val w = widthPx.coerceAtLeast(1f)
                        val x = change.position.x.coerceIn(0f, w)
                        val startFrac = startMs.toFloat() / safeTotal
                        val endFrac = endMs.toFloat() / safeTotal
                        val startX = startFrac * w
                        val endX = endFrac * w
                        val deltaMs = ((dragAmount / w) * safeTotal).toLong()

                        when {
                            kotlin.math.abs(x - startX) < 52f -> {
                                val ns = (startMs + deltaMs)
                                    .coerceIn(0L, (endMs - 250L).coerceAtLeast(0L))
                                val ne = min(endMs, ns + WhatsAppSpecs.MAX_DURATION_MS)
                                onTrimChange(ns, ne)
                            }
                            kotlin.math.abs(x - endX) < 52f -> {
                                val ne = (endMs + deltaMs)
                                    .coerceIn(startMs + 250L, min(safeTotal, startMs + WhatsAppSpecs.MAX_DURATION_MS))
                                onTrimChange(startMs, ne)
                            }
                            else -> {
                                val target = ((x / w) * safeTotal).toLong().coerceIn(0L, safeTotal)
                                onScrub(target)
                            }
                        }
                    }
                },
        ) {
            // Filmstrip row
            if (filmstrip.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxSize()) {
                    filmstrip.forEach { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
            }

            // Trim handles & playhead Canvas overlay
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val sX = (startMs.toFloat() / safeTotal).coerceIn(0f, 1f) * w
                val eX = (endMs.toFloat() / safeTotal).coerceIn(0f, 1f) * w
                val pX = (playheadMs.toFloat() / safeTotal).coerceIn(0f, 1f) * w

                // Dim outside trim selection
                if (sX > 0f) drawRect(dimMask, Offset.Zero, Size(sX, h))
                if (eX < w) drawRect(dimMask, Offset(eX, 0f), Size(w - eX, h))

                // Active window border
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(sX, 1.dp.toPx()),
                    size = Size(max(4f, eX - sX), h - 2.dp.toPx()),
                    cornerRadius = CornerRadius(6.dp.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()),
                )

                // Left & right chunky trim handles
                val hw = 9.dp.toPx()
                drawRoundRect(accent, Offset((sX - hw / 2f).coerceAtLeast(0f), 0f), Size(hw, h), CornerRadius(4.dp.toPx()))
                drawRoundRect(accent, Offset((eX - hw / 2f).coerceAtMost(w - hw), 0f), Size(hw, h), CornerRadius(4.dp.toPx()))

                // Playhead line
                drawLine(Color.White, Offset(pX, 0f), Offset(pX, h), strokeWidth = 2.5.dp.toPx())
                drawCircle(primary, radius = 5.dp.toPx(), center = Offset(pX, 6.dp.toPx()))
            }
        }

        // Waveform strip underneath
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .semantics { contentDescription = cdWaveform },
        ) {
            val w = size.width
            val h = size.height
            val bars = if (waveform.isNotEmpty()) waveform else List(48) { 0.1f }
            val step = w / bars.size
            val barW = (step * 0.58f).coerceAtLeast(2f)
            val sFrac = startMs.toFloat() / safeTotal
            val eFrac = endMs.toFloat() / safeTotal
            val pFrac = playheadMs.toFloat() / safeTotal

            bars.forEachIndexed { i, amp ->
                val frac = i.toFloat() / bars.size.coerceAtLeast(1)
                val barH = (amp * h * 0.92f).coerceAtLeast(4f)
                val color = when {
                    frac < sFrac || frac > eFrac -> waveColor.copy(alpha = 0.22f)
                    frac <= pFrac -> accent
                    else -> waveColor
                }
                drawRoundRect(
                    color = color,
                    topLeft = Offset(i * step + (step - barW) / 2f, (h - barH) / 2f),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                )
            }
        }

        // Time readout footer
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = String.format("%.1fs", startMs / 1000f),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = CircleShape,
            ) {
                Text(
                    text = String.format("%.1fs / 10.0s", (endMs - startMs) / 1000f),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            Text(
                text = String.format("%.1fs", endMs / 1000f),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Plays back the REAL encoded WebP frames with their exact per-frame durations.
 */
@Composable
fun EncodedFramePlayer(
    frames: List<Bitmap>,
    durationsMs: List<Int>,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    var index by remember(frames) { mutableIntStateOf(0) }

    LaunchedEffect(frames, durationsMs, isPlaying) {
        if (frames.size <= 1 || !isPlaying) return@LaunchedEffect
        while (true) {
            val dur = durationsMs.getOrElse(index) { 100 }.coerceAtLeast(16)
            delay(dur.toLong())
            index = (index + 1) % frames.size
        }
    }

    val current = frames.getOrNull(index.coerceIn(0, (frames.size - 1).coerceAtLeast(0)))
    if (current != null && !current.isRecycled) {
        Image(
            bitmap = current.asImageBitmap(),
            contentDescription = stringResource(R.string.cd_sticker_preview),
            contentScale = ContentScale.Fit,
            modifier = modifier,
        )
    }
}

/**
 * Small acoustic wave logo badge echoing the wikwok launcher icon.
 */
@Composable
fun WikwokWaveMark(
    modifier: Modifier = Modifier,
    barColor: Color = MaterialTheme.colorScheme.onPrimary,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(10.dp)
                .clip(CircleShape)
                .background(barColor),
        )
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(18.dp)
                .clip(CircleShape)
                .background(barColor),
        )
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(12.dp)
                .clip(CircleShape)
                .background(barColor),
        )
    }
}
