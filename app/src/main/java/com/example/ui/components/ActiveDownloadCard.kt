package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ActiveDownload
import com.example.data.model.DownloadStatus
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.HdrGold
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SuccessGreen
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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val animatedProgress by animateFloatAsState(
        targetValue = download.progress,
        animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
        label = "DownloadProgress"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.90f,
        animationSpec = infiniteRepeatable(
            animation = tween(800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "borderPulse"
    )

    val borderColor = when {
        download.isCompleted -> SuccessGreen.copy(alpha = 0.85f)
        download.isFailed -> ErrorRed.copy(alpha = 0.85f)
        download.isPaused -> HdrGold.copy(alpha = 0.75f)
        else -> NeonCyan.copy(alpha = pulseAlpha)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .border(1.5.dp, borderColor, RoundedCornerShape(22.dp))
            .testTag("active_download_card"),
        color = ObsidianSurface,
        tonalElevation = 8.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .background(
                                when {
                                    download.isCompleted -> SuccessGreen.copy(alpha = 0.15f)
                                    download.isFailed -> ErrorRed.copy(alpha = 0.15f)
                                    download.isPaused -> HdrGold.copy(alpha = 0.15f)
                                    else -> NeonCyan.copy(alpha = 0.15f)
                                },
                                CircleShape
                            ),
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
                            tint = when {
                                download.isCompleted -> SuccessGreen
                                download.isFailed -> ErrorRed
                                download.isPaused -> HdrGold
                                else -> NeonCyan
                            },
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                download.isCompleted -> "Saved to Device Storage!"
                                download.isFailed -> "Download Failed"
                                download.isPaused -> "Paused (${(animatedProgress * 100).toInt()}%)"
                                download.status == DownloadStatus.MERGING -> "Merging Audio + Video..."
                                else -> "Ultra Engine (${download.activeConnections}x Parallel)"
                            },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                            color = when {
                                download.isCompleted -> SuccessGreen
                                download.isFailed -> ErrorRed
                                download.isPaused -> HdrGold
                                else -> Color.White
                            }
                        )
                        Text(
                            text = "${download.quality.badge} • ${download.title}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.72f),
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
                                tint = Color.White.copy(alpha = 0.7f)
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
                                tint = Color.White.copy(alpha = 0.7f)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = when {
                    download.isCompleted -> SuccessGreen
                    download.isFailed -> ErrorRed
                    download.isPaused -> HdrGold
                    else -> NeonCyan
                },
                trackColor = Color(0xFF202434),
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${(animatedProgress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = if (download.isCompleted) SuccessGreen else NeonCyan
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
                    color = Color.White.copy(alpha = 0.75f)
                )
            }

            val openTarget = download.mediaStoreUri ?: download.localFilePath
            if (download.isCompleted && !openTarget.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SuccessGreen.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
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
                        fontSize = 11.sp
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
                            .testTag("open_in_gallery_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SuccessGreen,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.PermMedia, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Gallery", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }

                    Button(
                        onClick = { onPlay(openTarget) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("play_downloaded_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonCyan,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Watch", fontWeight = FontWeight.Bold, fontSize = 12.sp)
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
                            .testTag("share_downloaded_button"),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp)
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
