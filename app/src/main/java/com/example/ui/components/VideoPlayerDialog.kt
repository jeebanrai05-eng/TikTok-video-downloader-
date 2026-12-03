package com.example.ui.components

import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.HdrGold
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianCardBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextSecondary
import com.example.ui.util.FormatUtils

@Composable
fun VideoPlayerDialog(
    mediaUrlOrPath: String,
    title: String,
    onDismiss: () -> Unit,
    loudSoundDefault: Boolean = true,
    isDeviceAdaptedPreview: Boolean = false,
    sourceQualityNote: String = ""
) {
    val context = LocalContext.current
    var isBuffering by remember(mediaUrlOrPath) { mutableStateOf(true) }
    var hasPlaybackError by remember(mediaUrlOrPath) { mutableStateOf(false) }
    var isLoudSoundOn by remember(loudSoundDefault) { mutableStateOf(loudSoundDefault) }
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var mediaControllerRef by remember { mutableStateOf<MediaController?>(null) }
    var loudnessEnhancerRef by remember { mutableStateOf<LoudnessEnhancer?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .clip(RoundedCornerShape(24.dp))
                .testTag("video_player_dialog"),
            color = ObsidianSurface,
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                // Top bar with title and close button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(NeonCyan.copy(alpha = 0.15f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Player",
                            tint = NeonCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_player_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Player",
                            tint = Color.White
                        )
                    }
                }

                if (isDeviceAdaptedPreview) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(HdrGold.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                            .border(1.dp, HdrGold.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (sourceQualityNote.isNotBlank()) {
                                "Device-Safe Preview active • Download keeps full $sourceQualityNote"
                            } else {
                                "Device-Safe Preview active • Download keeps full original resolution"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = HdrGold,
                            fontSize = 10.5.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Video container
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(9f / 16f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    if (!hasPlaybackError) {
                        AndroidView(
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    val uri = when {
                                        mediaUrlOrPath.startsWith("http://") ||
                                            mediaUrlOrPath.startsWith("https://") ||
                                            mediaUrlOrPath.startsWith("content://") ||
                                            mediaUrlOrPath.startsWith("file://") -> Uri.parse(mediaUrlOrPath)
                                        else -> Uri.parse("file://$mediaUrlOrPath")
                                    }

                                    val mediaController = MediaController(ctx)
                                    mediaController.setAnchorView(this)
                                    mediaControllerRef = mediaController
                                    setMediaController(mediaController)

                                    if (mediaUrlOrPath.startsWith("http://") || mediaUrlOrPath.startsWith("https://")) {
                                        val headers = mutableMapOf(
                                            "User-Agent" to com.example.data.api.TikTokNetworkClient.DESKTOP_USER_AGENT,
                                            "Referer" to "https://www.tiktok.com/"
                                        )
                                        com.example.data.api.TikTokNetworkClient.cookieHeaderFor(mediaUrlOrPath)?.let { cookie ->
                                            headers["Cookie"] = cookie
                                        }
                                        setVideoURI(uri, headers)
                                    } else {
                                        setVideoURI(uri)
                                    }

                                    setOnPreparedListener { mp ->
                                        isBuffering = false
                                        hasPlaybackError = false
                                        mp.isLooping = true
                                        runCatching {
                                            loudnessEnhancerRef?.release()
                                            val enhancer = LoudnessEnhancer(mp.audioSessionId)
                                            enhancer.setTargetGain(if (isLoudSoundOn) 650 else 0)
                                            enhancer.enabled = isLoudSoundOn
                                            loudnessEnhancerRef = enhancer
                                        }
                                        start()
                                    }

                                    setOnErrorListener { _, _, _ ->
                                        isBuffering = false
                                        hasPlaybackError = true
                                        true
                                    }
                                    videoViewRef = this
                                }
                            },
                            modifier = Modifier.matchParentSize()
                        )
                    }

                    if (isBuffering && !hasPlaybackError) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                color = NeonCyan,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = if (isDeviceAdaptedPreview) "Loading device-safe stream..." else "Buffering stream...",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }

                    if (hasPlaybackError) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = "Playback unsupported",
                                tint = HdrGold,
                                modifier = Modifier.size(42.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Hardware decoder cannot preview this stream",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "You can still download the full original video or open it in an external player.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Button(
                                onClick = { FormatUtils.openDeviceGallery(context, mediaUrlOrPath) },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color.Black),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("player_error_open_external")
                            ) {
                                Icon(Icons.Default.PermMedia, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Open in Device Player", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (isLoudSoundOn) SuccessGreen.copy(alpha = 0.16f) else ObsidianSurfaceVariant
                            )
                            .border(
                                1.dp,
                                if (isLoudSoundOn) SuccessGreen.copy(alpha = 0.65f) else ObsidianCardBorder,
                                RoundedCornerShape(999.dp)
                            )
                            .clickable {
                                val next = !isLoudSoundOn
                                isLoudSoundOn = next
                                runCatching {
                                    loudnessEnhancerRef?.setTargetGain(if (next) 650 else 0)
                                    loudnessEnhancerRef?.enabled = next
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("player_loud_sound_toggle")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = "Toggle Loud Sound",
                            tint = if (isLoudSoundOn) SuccessGreen else TextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (isLoudSoundOn) "Loud Sound ON (+6dB)" else "Loud Sound OFF",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (isLoudSoundOn) SuccessGreen else TextSecondary,
                            fontSize = 11.sp
                        )
                    }

                    androidx.compose.material3.TextButton(
                        onClick = { FormatUtils.openDeviceGallery(context, mediaUrlOrPath) }
                    ) {
                        Text(
                            text = "Open in Gallery ↗",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { loudnessEnhancerRef?.release() }
            loudnessEnhancerRef = null
            runCatching { mediaControllerRef?.hide() }
            mediaControllerRef = null
            runCatching {
                videoViewRef?.setMediaController(null)
                videoViewRef?.stopPlayback()
                videoViewRef?.suspend()
            }
            videoViewRef = null
        }
    }
}
