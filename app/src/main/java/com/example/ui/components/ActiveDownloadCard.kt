package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.example.ui.theme.UltraPurple
import com.example.ui.util.FormatUtils

@Composable
fun ActiveDownloadCard(
    download: ActiveDownload,
    onCancel: () -> Unit,
    onPause: () -> Unit = {},
    onResume: () -> Unit = {},
    onRetry: () -> Unit = {},
    onPlay: (filePath: String) -> Unit,
    onDismiss: () -> Unit,
    liteMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val animatedProgress by animateFloatAsState(
        targetValue = download.progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = if (liteMode) 120 else 240, easing = FastOutSlowInEasing),
        label = "DownloadProgress"
    )

    val pulseAlpha: Float = if (liteMode) {
        0.78f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "pulse")
        infiniteTransition.animateFloat(
            initialValue = 0.42f,
            targetValue = 0.94f,
            animationSpec = infiniteRepeatable(
                animation = tween(900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "borderPulse"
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
        download.isCompleted -> Brush.horizontalGradient(listOf(SuccessGreen, NeonCyan))
        download.isFailed -> Brush.horizontalGradient(listOf(ErrorRed, NeonMagenta))
        download.isPaused -> Brush.horizontalGradient(listOf(HdrGold, NeonMagenta))
        else -> Brush.horizontalGradient(
            listOf(NeonCyan.copy(alpha = pulseAlpha), ElectricBlue, NeonMagenta.copy(alpha = pulseAlpha))
        )
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .border(1.4.dp, borderBrush, RoundedCornerShape(22.dp))
            .testTag("active_download_card"),
        color = ObsidianSurface,
        tonalElevation = 10.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF0A1428), ObsidianSurface)
                    )
                )
                .padding(16.dp)
        ) {
            // Top Header & Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(accentColor.copy(alpha = 0.14f), CircleShape)
                            .border(1.dp, accentColor.copy(alpha = 0.55f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when {
                                download.isCompleted -> Icons.Default.CheckCircle
                                download.isPaused -> Icons.Default.Pause
                                download.isFailed -> Icons.Default.Refresh
                                else -> Icons.Default.Speed
                            },
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                download.isCompleted -> "Saved in Original Quality"
                                download.isFailed -> "Transfer Interrupted"
                                download.isPaused -> "Paused (${(animatedProgress * 100).toInt()}%)"
                                download.status == DownloadStatus.MERGING -> "Boosting Audio & Muxing..."
                                else -> "Ultra Turbo Transfer (${download.activeConnections}x)"
                            },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                            color = if (download.isCompleted) SuccessGreen else Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = download.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!download.isCompleted && !download.isFailed) {
                        IconButton(
                            onClick = if (download.isPaused) onResume else onPause,
                            modifier = Modifier.testTag("pause_resume_download_button")
                        ) {
                            Icon(
                                imageVector = if (download.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (download.isPaused) "Resume Download" else "Pause Download",
                                tint = if (download.isPaused) NeonCyan else HdrGold
                            )
                        }
                    } else if (download.isFailed) {
                        IconButton(
                            onClick = onRetry,
                            modifier = Modifier.testTag("retry_download_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Retry Download",
                                tint = NeonCyan
                            )
                        }
                    }

                    if (!download.isCompleted) {
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier.testTag("cancel_download_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cancel,
                                contentDescription = "Cancel Download",
                                tint = Color.White.copy(alpha = 0.72f)
                            )
                        }
                    } else {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("dismiss_download_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cancel,
                                contentDescription = "Dismiss",
                                tint = Color.White.copy(alpha = 0.72f)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Spec Telemetry Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MiniCardBadge(text = download.quality.badge, tint = NeonCyan)
                if (download.fps >= 60) {
                    MiniCardBadge(text = "${download.fps}FPS", tint = HdrGold)
                }
                if (download.loudSoundApplied) {
                    MiniCardBadge(text = "LOUD +6dB", tint = SuccessGreen, icon = Icons.AutoMirrored.Filled.VolumeUp)
                }
                if (!download.isCompleted && download.activeConnections > 1) {
                    MiniCardBadge(text = "${download.activeConnections}x CDN", tint = UltraPurple, icon = Icons.Default.Bolt)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Gradient Progress Track
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(9.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFF19223A))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress.coerceAtLeast(if (download.isCompleted) 1f else 0.02f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            Brush.horizontalGradient(
                                if (download.isCompleted) {
                                    listOf(SuccessGreen, NeonCyan)
                                } else {
                                    listOf(NeonCyan, ElectricBlue, NeonMagenta)
                                }
                            )
                        )
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${(animatedProgress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Black),
                    color = accentColor
                )

                if (!download.isCompleted && !download.isPaused && download.speedBytesPerSec > 0) {
                    Text(
                        text = "⚡ ${FormatUtils.formatSpeed(download.speedBytesPerSec)}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = HdrGold
                    )
                }

                val transferredText = if (download.totalBytes > 0) {
                    "${FormatUtils.formatBytes(download.bytesDownloaded)} / ${FormatUtils.formatBytes(download.totalBytes)}"
                } else {
                    FormatUtils.formatBytes(download.bytesDownloaded)
                }
                Text(
                    text = transferredText,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }

            val openTarget = download.mediaStoreUri ?: download.localFilePath
            if (download.isCompleted && !openTarget.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SuccessGreen.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                        .border(1.dp, SuccessGreen.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        tint = SuccessGreen,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = download.statusMessage.ifBlank { "Saved directly to Device Gallery" },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = SuccessGreen,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            FormatUtils.openDeviceGallery(context, openTarget, download.quality.name)
                        },
                        modifier = Modifier
                            .weight(1.2f)
                            .height(48.dp)
                            .testTag("open_in_gallery_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SuccessGreen,
                            contentColor = Color(0xFF03140D)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Default.PermMedia, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Gallery", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                    }

                    Button(
                        onClick = { onPlay(openTarget) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("play_downloaded_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonCyan,
                            contentColor = Color(0xFF031418)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Watch", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                    }

                    OutlinedButton(
                        onClick = {
                            FormatUtils.shareFile(
                                context = context,
                                filePath = openTarget,
                                mimeType = FormatUtils.detectMimeType(openTarget, download.quality.name)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("share_downloaded_button"),
                        border = BorderStroke(1.dp, ObsidianCardBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Share", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniCardBadge(
    text: String,
    tint: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .background(ObsidianSurfaceVariant, RoundedCornerShape(6.dp))
            .border(1.dp, tint.copy(alpha = 0.42f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(11.dp))
            Spacer(modifier = Modifier.width(3.dp))
        }
        Text(
            text = text,
            color = tint,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1
        )
    }
}
