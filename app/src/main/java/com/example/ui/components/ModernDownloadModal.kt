package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.ActiveDownload
import com.example.data.model.DownloadStatus
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.HdrGold
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonMagenta
import com.example.ui.theme.ObsidianCardBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.ui.theme.UltraPurple
import com.example.ui.util.FormatUtils

@Composable
fun ModernDownloadModal(
    download: ActiveDownload,
    onCancel: () -> Unit,
    onPause: () -> Unit = {},
    onResume: () -> Unit = {},
    onRetry: () -> Unit = {},
    onMinimize: () -> Unit,
    onPlay: (filePath: String) -> Unit,
    onDismiss: () -> Unit,
    liteMode: Boolean = false
) {
    val context = LocalContext.current

    val animatedProgress by animateFloatAsState(
        targetValue = download.progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = if (liteMode) 120 else 220, easing = FastOutSlowInEasing),
        label = "ModalProgress"
    )

    val rotationAngle: Float
    val glowPulse: Float
    if (liteMode) {
        rotationAngle = 0f
        glowPulse = 0.80f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "modal_studio_anim")
        rotationAngle = infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(2400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "ringSpin"
        ).value
        glowPulse = infiniteTransition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(1200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "glowPulse"
        ).value
    }

    val accentColor = when {
        download.isCompleted -> SuccessGreen
        download.isFailed -> ErrorRed
        download.isPaused -> HdrGold
        download.status == DownloadStatus.MERGING -> UltraPurple
        else -> NeonCyan
    }

    val borderBrush = when {
        download.isCompleted -> Brush.linearGradient(listOf(SuccessGreen, NeonCyan))
        download.isFailed -> Brush.linearGradient(listOf(ErrorRed, NeonMagenta))
        download.isPaused -> Brush.linearGradient(listOf(HdrGold, NeonMagenta))
        else -> Brush.linearGradient(
            listOf(
                NeonCyan.copy(alpha = glowPulse),
                ElectricBlue.copy(alpha = 0.85f),
                NeonMagenta.copy(alpha = glowPulse * 0.85f)
            )
        )
    }

    Dialog(
        onDismissRequest = onMinimize,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(28.dp))
                .border(1.5.dp, borderBrush, RoundedCornerShape(28.dp))
                .testTag("modern_download_modal"),
            color = Color(0xFF060B16),
            tonalElevation = 16.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF091224), Color(0xFF060B16), Color(0xFF0B0819))
                        )
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 1. Sleek Top Studio Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(accentColor.copy(alpha = 0.14f))
                                .border(1.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(accentColor, CircleShape)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            val headerText = when {
                                download.isCompleted -> "TRANSFER COMPLETE"
                                download.isFailed -> "TRANSFER INTERRUPTED"
                                download.isPaused -> "TRANSFER PAUSED"
                                download.status == DownloadStatus.MERGING -> "AUDIO BOOST & MUX"
                                else -> "4K 120FPS ENGINE"
                            }
                            Text(
                                text = headerText,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Black),
                                color = accentColor,
                                fontSize = 10.sp,
                                letterSpacing = 0.8.sp
                            )
                        }

                        IconButton(
                            onClick = if (download.isCompleted) onDismiss else onMinimize,
                            modifier = Modifier
                                .size(34.dp)
                                .background(ObsidianSurfaceVariant, CircleShape)
                                .border(1.dp, ObsidianCardBorder, CircleShape)
                        ) {
                            Icon(
                                imageVector = if (download.isCompleted) Icons.Default.Close else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (download.isCompleted) "Close" else "Minimize",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // 2. Dual-Ring Precision Progress Gauge
                    Box(
                        modifier = Modifier.size(146.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.matchParentSize()) {
                            val strokeW = 10.dp.toPx()
                            val inset = strokeW / 2f + 4.dp.toPx()
                            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)

                            // Ambient inner glass circle
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(accentColor.copy(alpha = 0.16f), Color(0xFF0A1222)),
                                    center = center,
                                    radius = size.minDimension * 0.42f
                                ),
                                radius = size.minDimension * 0.42f
                            )

                            // Background track ring
                            drawArc(
                                color = Color(0xFF1A2540),
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = strokeW)
                            )

                            // Subtle orbiting scanner arc when active (skipped in Lite mode)
                            if (!liteMode && !download.isCompleted && !download.isPaused && !download.isFailed) {
                                drawArc(
                                    color = NeonCyan.copy(alpha = 0.25f),
                                    startAngle = rotationAngle,
                                    sweepAngle = 70f,
                                    useCenter = false,
                                    topLeft = Offset(2.dp.toPx(), 2.dp.toPx()),
                                    size = Size(size.width - 4.dp.toPx(), size.height - 4.dp.toPx()),
                                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                                )
                            }

                            // Main gradient progress arc
                            drawArc(
                                brush = Brush.sweepGradient(
                                    if (download.isCompleted) {
                                        listOf(SuccessGreen, NeonCyan, SuccessGreen)
                                    } else {
                                        listOf(NeonCyan, ElectricBlue, NeonMagenta, HdrGold, NeonCyan)
                                    }
                                ),
                                startAngle = -90f,
                                sweepAngle = (animatedProgress * 360f).coerceAtLeast(if (download.isCompleted) 360f else 4f),
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (download.isCompleted) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = SuccessGreen,
                                    modifier = Modifier.size(38.dp)
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "100%",
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black),
                                    color = SuccessGreen
                                )
                            } else {
                                Text(
                                    text = "${(animatedProgress * 100).toInt()}%",
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = (-0.5).sp
                                    ),
                                    color = Color.White
                                )
                                val badgeInside = when {
                                    download.isPaused -> "PAUSED"
                                    download.isFailed -> "RETRY"
                                    download.status == DownloadStatus.MERGING -> "MUXING"
                                    download.fps >= 60 -> "${download.fps}FPS"
                                    else -> download.quality.badge
                                }
                                Text(
                                    text = badgeInside,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                    color = accentColor,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // 3. Title & Live Status Subtitle
                    Text(
                        text = download.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = download.statusMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // 4. Spec Telemetry Badges Row (Quality • FPS • Loud Audio • Threads)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ModalSpecChip(
                            icon = Icons.Default.HighQuality,
                            label = download.quality.badge,
                            tint = NeonCyan
                        )
                        if (download.fps >= 60) {
                            Spacer(modifier = Modifier.width(6.dp))
                            ModalSpecChip(
                                icon = Icons.Default.Bolt,
                                label = "${download.fps}FPS",
                                tint = HdrGold
                            )
                        }
                        if (download.loudSoundApplied) {
                            Spacer(modifier = Modifier.width(6.dp))
                            ModalSpecChip(
                                icon = Icons.AutoMirrored.Filled.VolumeUp,
                                label = "LOUD +6dB",
                                tint = SuccessGreen
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // 5. 3-Column Bento Telemetry Grid
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val speedLabel = when {
                            download.isCompleted -> "Done"
                            download.isPaused -> "0 B/s"
                            download.speedBytesPerSec > 0L -> FormatUtils.formatSpeed(download.speedBytesPerSec)
                            else -> "Probing"
                        }
                        val transferredLabel = if (download.totalBytes > 0L) {
                            FormatUtils.formatBytes(download.bytesDownloaded)
                        } else {
                            FormatUtils.formatBytes(download.bytesDownloaded)
                        }
                        val totalSubLabel = if (download.totalBytes > 0L) {
                            "of ${FormatUtils.formatBytes(download.totalBytes)}"
                        } else {
                            "${download.activeConnections}x CDN"
                        }
                        val etaLabel = when {
                            download.isCompleted -> "Saved"
                            download.isPaused -> "Paused"
                            download.etaSeconds > 0 -> "${download.etaSeconds}s"
                            else -> "${download.activeConnections}x Thr"
                        }

                        TelemetryBentoCell(
                            label = "SPEED",
                            value = speedLabel,
                            valueColor = HdrGold,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryBentoCell(
                            label = "TRANSFERRED",
                            value = transferredLabel,
                            subtitle = totalSubLabel,
                            valueColor = NeonCyan,
                            modifier = Modifier.weight(1.15f)
                        )
                        TelemetryBentoCell(
                            label = if (download.etaSeconds > 0) "ETA" else "THREADS",
                            value = etaLabel,
                            valueColor = Color.White,
                            modifier = Modifier.weight(0.9f)
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // 6. Sleek Pipeline Stage Pills
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, ObsidianCardBorder, RoundedCornerShape(14.dp)),
                        color = ObsidianSurfaceVariant
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PipelineStepPill(
                                number = "1",
                                label = "CDN Stream",
                                isDone = download.bytesDownloaded > 0 || download.isCompleted,
                                isActive = !download.isCompleted && download.bytesDownloaded == 0L,
                                modifier = Modifier.weight(1f)
                            )
                            PipelineStepPill(
                                number = "2",
                                label = if (download.loudSoundApplied) "Loud Audio Mux" else "Lossless Mux",
                                isDone = download.isCompleted,
                                isActive = download.status == DownloadStatus.MERGING || (!download.isCompleted && download.bytesDownloaded > 0L),
                                modifier = Modifier.weight(1.15f)
                            )
                            PipelineStepPill(
                                number = "3",
                                label = "Gallery",
                                isDone = download.isCompleted,
                                isActive = download.status == DownloadStatus.MERGING,
                                modifier = Modifier.weight(0.85f)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // 7. Action Buttons Bar
                    val openTarget = download.mediaStoreUri ?: download.localFilePath
                    if (download.isCompleted && !openTarget.isNullOrBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    FormatUtils.openDeviceGallery(context, openTarget, download.quality.name)
                                    onDismiss()
                                },
                                modifier = Modifier
                                    .weight(1.25f)
                                    .height(48.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SuccessGreen,
                                    contentColor = Color(0xFF03140D)
                                ),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Default.PermMedia, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Open Gallery", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                            }

                            Button(
                                onClick = {
                                    onPlay(openTarget)
                                    onDismiss()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Brush.horizontalGradient(listOf(NeonCyan, ElectricBlue))),
                                contentPadding = PaddingValues(0.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.Transparent,
                                    contentColor = Color(0xFF031319)
                                ),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Watch", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onCancel,
                                modifier = Modifier
                                    .weight(0.95f)
                                    .height(48.dp)
                                    .testTag("modal_cancel_button"),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, ObsidianCardBorder),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary)
                            ) {
                                Text("Cancel", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }

                            if (download.isFailed) {
                                Button(
                                    onClick = onRetry,
                                    modifier = Modifier
                                        .weight(1.25f)
                                        .height(48.dp)
                                        .testTag("modal_retry_button"),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ErrorRed,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Retry", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            } else if (download.isPaused) {
                                Button(
                                    onClick = onResume,
                                    modifier = Modifier
                                        .weight(1.25f)
                                        .height(48.dp)
                                        .testTag("modal_resume_button"),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = NeonCyan,
                                        contentColor = Color(0xFF031418)
                                    )
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Resume", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                                }
                            } else {
                                Button(
                                    onClick = onPause,
                                    modifier = Modifier
                                        .weight(1.15f)
                                        .height(48.dp)
                                        .testTag("modal_pause_button"),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = HdrGold.copy(alpha = 0.20f),
                                        contentColor = HdrGold
                                    )
                                ) {
                                    Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Pause", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }

                            Button(
                                onClick = onMinimize,
                                modifier = Modifier
                                    .weight(0.95f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ObsidianSurfaceVariant,
                                    contentColor = NeonCyan
                                )
                            ) {
                                Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Hide", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModalSpecChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .background(tint.copy(alpha = 0.13f), RoundedCornerShape(8.dp))
            .border(1.dp, tint.copy(alpha = 0.42f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1
        )
    }
}

@Composable
private fun TelemetryBentoCell(
    label: String,
    value: String,
    subtitle: String? = null,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, ObsidianCardBorder, RoundedCornerShape(12.dp)),
        color = ObsidianSurface
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = TextTertiary,
                letterSpacing = 0.6.sp
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 9.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PipelineStepPill(
    number: String,
    label: String,
    isDone: Boolean,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .background(
                    when {
                        isDone -> SuccessGreen
                        isActive -> NeonCyan
                        else -> Color(0xFF232E47)
                    },
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isDone) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(12.dp)
                )
            } else {
                Text(
                    text = number,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    color = if (isActive) Color.Black else TextSecondary
                )
            }
        }
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (isDone || isActive) FontWeight.Bold else FontWeight.Medium,
            color = when {
                isDone -> SuccessGreen
                isActive -> Color.White
                else -> TextTertiary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
