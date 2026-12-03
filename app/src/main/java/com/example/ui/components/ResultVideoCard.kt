package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.engine.DeviceHardwareCapabilities
import com.example.data.engine.UltraVideoEngine
import com.example.data.model.DownloadQuality
import com.example.data.model.VideoMetadata
import com.example.data.model.VideoStreamOption
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricIndigo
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
fun ResultVideoCard(
    metadata: VideoMetadata,
    selectedQuality: DownloadQuality,
    onQualitySelected: (DownloadQuality) -> Unit,
    onDownloadClick: (VideoMetadata, DownloadQuality) -> Unit,
    onPreviewClick: (url: String, title: String) -> Unit,
    onGenerateAiClick: (VideoMetadata) -> Unit,
    onDownloadPhotoSlide: (url: String, index: Int) -> Unit = { _, _ -> },
    loudSoundEnabled: Boolean = true,
    onLoudSoundChange: (Boolean) -> Unit = {},
    deviceCapabilities: DeviceHardwareCapabilities? = null,
    onPreviewAdaptedClick: ((url: String, title: String, isAdapted: Boolean, sourceNote: String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val previewSelection = remember(metadata, deviceCapabilities) {
        if (deviceCapabilities != null) {
            UltraVideoEngine.selectSafePreviewUrl(metadata, deviceCapabilities)
        } else {
            metadata.bestVideoUrl to false
        }
    }
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .border(1.dp, ObsidianCardBorder, RoundedCornerShape(22.dp))
            .testTag("result_video_card"),
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            // Creator & Genuine Source Quality Badge Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = metadata.authorAvatar.ifEmpty { "https://picsum.photos/seed/user/100/100" },
                    contentDescription = "Creator Avatar",
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, NeonCyan, CircleShape),
                    contentScale = ContentScale.Crop
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = metadata.authorNickname,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = metadata.authorUsername,
                        style = MaterialTheme.typography.bodySmall,
                        color = NeonCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .background(
                            if (metadata.hasGenuine8k) HdrGold.copy(alpha = 0.22f) else NeonMagenta.copy(alpha = 0.2f),
                            RoundedCornerShape(8.dp)
                        )
                        .border(
                            1.dp,
                            if (metadata.hasGenuine8k) HdrGold else NeonMagenta.copy(alpha = 0.7f),
                            RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (metadata.isPhotoSlide) {
                            "📸 Photo Slides"
                        } else {
                            "🎬 ${metadata.maxDetectedResolution}"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = Color.White,
                        fontSize = 10.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Video Preview thumbnail container
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black)
                    .clickable {
                        val previewUrl = previewSelection.first
                        if (previewUrl.isNotBlank()) {
                            if (onPreviewAdaptedClick != null) {
                                onPreviewAdaptedClick(
                                    previewUrl,
                                    metadata.title,
                                    previewSelection.second,
                                    metadata.maxDetectedResolution
                                )
                            } else {
                                onPreviewClick(previewUrl, metadata.title)
                            }
                        }
                    }
                    .testTag("preview_thumbnail_box")
            ) {
                AsyncImage(
                    model = metadata.coverUrl.ifEmpty { metadata.images.firstOrNull() ?: "https://picsum.photos/seed/vid/600/400" },
                    contentDescription = "Video Thumbnail",
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop
                )

                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))
                            )
                        )
                )

                if (!metadata.isPhotoSlide || metadata.bestVideoUrl.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(54.dp)
                            .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                            .border(1.5.dp, NeonCyan, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Play preview",
                            tint = NeonCyan,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                if (previewSelection.second) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
                            .border(1.dp, HdrGold.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "Device-Safe Preview",
                            color = HdrGold,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (metadata.isPhotoSlide) "${metadata.images.size} Photos" else FormatUtils.formatDuration(metadata.durationSeconds),
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (previewSelection.second) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Preview uses device-safe HD stream so playback never freezes • Download saves full ${metadata.maxDetectedResolution}",
                    style = MaterialTheme.typography.labelSmall,
                    color = HdrGold.copy(alpha = 0.9f),
                    fontSize = 10.sp
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Video Title
            Text(
                text = metadata.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 22.sp
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Metrics row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MetricItem(Icons.Default.Visibility, FormatUtils.formatCount(metadata.playCount))
                MetricItem(Icons.Default.Favorite, FormatUtils.formatCount(metadata.likeCount), tint = NeonMagenta)
                MetricItem(Icons.Default.ChatBubbleOutline, FormatUtils.formatCount(metadata.commentCount))
                MetricItem(Icons.Default.Share, FormatUtils.formatCount(metadata.shareCount))
            }

            // Genuine Source Quality Inspection Banner with Bento Spec Pills
            if (!metadata.isPhotoSlide) {
                Spacer(modifier = Modifier.height(12.dp))
                val isHighFps = metadata.sourceFps >= 60
                val bannerTint = when {
                    metadata.hasGenuine8k || isHighFps -> HdrGold
                    metadata.hasGenuine4k -> NeonCyan
                    else -> NeonCyan
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, bannerTint.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
                        .testTag("source_quality_report_banner"),
                    color = ObsidianSurfaceVariant
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = Icons.Default.HighQuality,
                                    contentDescription = null,
                                    tint = bannerTint,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(7.dp))
                                Text(
                                    text = "Verified Source Specs",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = metadata.maxDetectedResolution,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Black),
                                color = bannerTint,
                                fontSize = 10.sp
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (metadata.sourceWidth > 0 && metadata.sourceHeight > 0) {
                                SourceSpecPill(
                                    label = "${metadata.sourceWidth}×${metadata.sourceHeight}",
                                    tint = NeonCyan
                                )
                            }
                            if (metadata.sourceFps > 0) {
                                SourceSpecPill(
                                    label = "${metadata.sourceFps}FPS",
                                    tint = if (isHighFps) HdrGold else TextSecondary,
                                    isHighlighted = isHighFps
                                )
                            }
                            if (metadata.hasHdr) {
                                SourceSpecPill(label = "HDR+", tint = HdrGold, isHighlighted = true)
                            }
                            if (metadata.sourceCodec.isNotBlank()) {
                                SourceSpecPill(label = metadata.sourceCodec, tint = UltraPurple)
                            }
                            if (metadata.sourceBitrateBps > 0L) {
                                SourceSpecPill(label = "${metadata.sourceBitrateBps / 1000L} kbps", tint = SuccessGreen)
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = when {
                                metadata.hasGenuine8k -> "Genuine 8K source • Bit-for-bit lossless preservation"
                                metadata.hasGenuine4k && metadata.sourceFps >= 120 -> "Genuine 4K 120FPS Ultra source • Zero watermark"
                                metadata.hasGenuine4k -> "Genuine 4K source detected • Lossless preservation"
                                else -> "Honest source match: ${metadata.maxDetectedResolution} (No fake upscaling)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            fontSize = 10.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Photo Carousel Slides Gallery (when TikTok photo post detected)
            if (metadata.isPhotoSlide) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, HdrGold.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
                    color = ObsidianSurfaceVariant
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Collections, contentDescription = null, tint = HdrGold, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "PHOTO CAROUSEL (${metadata.images.size} SLIDES)",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                    color = HdrGold
                                )
                            }
                            Button(
                                onClick = { onDownloadClick(metadata, DownloadQuality.PHOTO_SLIDE_ULTRA) },
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = HdrGold, contentColor = Color.Black)
                            ) {
                                Text("Save All", fontSize = 11.sp, fontWeight = FontWeight.Black)
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            metadata.images.forEachIndexed { idx, imgUrl ->
                                val slideNumber = idx + 1
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .width(96.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(ObsidianSurface)
                                        .border(1.dp, ObsidianCardBorder, RoundedCornerShape(12.dp))
                                        .clickable { onDownloadPhotoSlide(imgUrl, slideNumber) }
                                        .padding(6.dp)
                                ) {
                                    AsyncImage(
                                        model = imgUrl,
                                        contentDescription = "Photo Slide $slideNumber",
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(110.dp)
                                            .clip(RoundedCornerShape(8.dp)),
                                        contentScale = ContentScale.Crop
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "Save #$slideNumber",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = NeonCyan,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            // Dedicated Audio Extractor Section
            if (metadata.audioUrl.isNotBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, NeonCyan.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
                    color = ObsidianSurfaceVariant
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Audiotrack,
                                    contentDescription = null,
                                    tint = NeonCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "AUDIO EXTRACTOR (320kbps MP3)",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                    color = NeonCyan,
                                    letterSpacing = 0.5.sp
                                )
                            }
                            Text(
                                text = "Music/TikSave",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.5f),
                                fontSize = 10.sp
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = metadata.musicTitle.ifEmpty { "Original Sound Soundtrack" },
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onDownloadClick(metadata, DownloadQuality.AUDIO_ONLY) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                border = BorderStroke(1.dp, ObsidianCardBorder)
                            ) {
                                Text("🎵 Original", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }

                            Button(
                                onClick = { onDownloadClick(metadata, DownloadQuality.AUDIO_HIGH_SOUND) },
                                modifier = Modifier.weight(1.1f),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color.Black)
                            ) {
                                Text("🔊 High Sound", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }

                            OutlinedButton(
                                onClick = { onDownloadClick(metadata, DownloadQuality.AUDIO_VFX_SOUND) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                border = BorderStroke(1.dp, ObsidianCardBorder)
                            ) {
                                Text("🎙️ VFX/Voice", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            // Quality Selection Header
            Text(
                text = "SELECT GENUINE STREAM RESOLUTION",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = NeonCyan,
                letterSpacing = 1.sp
            )

            Spacer(modifier = Modifier.height(10.dp))

            if (metadata.streamOptions.isNotEmpty() && !metadata.isPhotoSlide) {
                metadata.streamOptions.forEach { opt ->
                    StreamOptionRow(
                        option = opt,
                        isSelected = selectedQuality == opt.quality,
                        onSelect = { onQualitySelected(opt.quality) }
                    )
                }
            } else {
                metadata.availableQualities.forEach { q ->
                    val size = when (q) {
                        DownloadQuality.ULTRA_8K_120FPS -> metadata.ultra8kSize
                        DownloadQuality.HDR_ULTRA -> metadata.ultraHdrSize
                        DownloadQuality.QHD_2K -> metadata.qhd2kSize
                        DownloadQuality.HD_STANDARD -> metadata.standardHdSize
                        DownloadQuality.NORMAL_720P -> metadata.normal720pSize
                        DownloadQuality.LOW_480P -> metadata.low480pSize
                        DownloadQuality.AUDIO_ONLY, DownloadQuality.AUDIO_HIGH_SOUND, DownloadQuality.AUDIO_VFX_SOUND -> 4_200_000L
                        DownloadQuality.PHOTO_SLIDE_ULTRA, DownloadQuality.COVER_IMAGE -> 1_800_000L
                    }
                    QualityOptionRow(
                        quality = q,
                        isSelected = selectedQuality == q,
                        fileSize = size,
                        onSelect = { onQualitySelected(q) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Interactive Original Loud Sound (+6dB) Toggle Pill
            if (!metadata.isPhotoSlide || metadata.audioUrl.isNotBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .border(
                            1.dp,
                            if (loudSoundEnabled) SuccessGreen.copy(alpha = 0.55f) else ObsidianCardBorder,
                            RoundedCornerShape(14.dp)
                        )
                        .clickable { onLoudSoundChange(!loudSoundEnabled) }
                        .testTag("toggle_loud_sound_result"),
                    color = if (loudSoundEnabled) SuccessGreen.copy(alpha = 0.10f) else ObsidianSurfaceVariant
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .background(
                                        if (loudSoundEnabled) SuccessGreen.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f),
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = "Original Loud Sound",
                                    tint = if (loudSoundEnabled) SuccessGreen else TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Original Loud Sound (+6dB)",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (loudSoundEnabled) {
                                        "Peak-safe dynamic boost ON • Keeps 4K/120FPS untouched"
                                    } else {
                                        "Standard source audio gain"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (loudSoundEnabled) SuccessGreen else TextSecondary,
                                    fontSize = 10.sp
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = loudSoundEnabled,
                            onCheckedChange = onLoudSoundChange,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF03140D),
                                checkedTrackColor = SuccessGreen,
                                uncheckedThumbColor = Color.Gray,
                                uncheckedTrackColor = ObsidianSurface
                            )
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            val selectedOpt = metadata.resolveOption(selectedQuality)
            val buttonLabel = selectedOpt?.badge ?: selectedQuality.badge

            Button(
                onClick = { onDownloadClick(metadata, selectedQuality) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(
                        Brush.horizontalGradient(listOf(NeonCyan, ElectricBlue, SuccessGreen)),
                        RoundedCornerShape(15.dp)
                    )
                    .testTag("btn_download_selected"),
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.Transparent,
                    contentColor = Color(0xFF021114)
                ),
                shape = RoundedCornerShape(15.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "DOWNLOAD ${buttonLabel.uppercase()}",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.6.sp
                    )
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onDownloadClick(metadata, DownloadQuality.COVER_IMAGE) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("btn_download_cover"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    border = BorderStroke(1.dp, ObsidianCardBorder)
                ) {
                    Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("HD Cover", fontSize = 12.sp)
                }

                Button(
                    onClick = { onGenerateAiClick(metadata) },
                    modifier = Modifier
                        .weight(1.3f)
                        .height(48.dp)
                        .testTag("btn_ai_viral_pack"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricIndigo,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("AI Viral Hooks", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun MetricItem(
    icon: ImageVector,
    value: String,
    tint: Color = Color.White.copy(alpha = 0.7f)
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(value, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
    }
}

@Composable
private fun StreamOptionRow(
    option: VideoStreamOption,
    isSelected: Boolean,
    onSelect: () -> Unit
) {
    val borderColor by animateColorAsState(
        targetValue = when {
            isSelected -> NeonCyan
            option.isOriginalSource -> HdrGold.copy(alpha = 0.45f)
            else -> ObsidianCardBorder
        },
        animationSpec = tween(200),
        label = "stream_border"
    )
    val bgColor by animateColorAsState(
        targetValue = if (isSelected) NeonCyan.copy(alpha = 0.14f) else ObsidianSurfaceVariant,
        animationSpec = tween(200),
        label = "stream_bg"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable { onSelect() }
            .testTag("quality_option_${option.quality.name}"),
        color = bgColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = option.label,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (isSelected) NeonCyan else Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    if (option.fps >= 60) {
                        Box(
                            modifier = Modifier
                                .background(HdrGold.copy(alpha = 0.22f), RoundedCornerShape(5.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${option.fps}FPS",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Black,
                                color = HdrGold
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    if (option.isOriginalSource) {
                        Box(
                            modifier = Modifier
                                .background(SuccessGreen.copy(alpha = 0.18f), RoundedCornerShape(5.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "ORIGINAL",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Black,
                                color = SuccessGreen
                            )
                        }
                    } else if (option.isGenuine8k) {
                        Box(
                            modifier = Modifier
                                .background(HdrGold.copy(alpha = 0.22f), RoundedCornerShape(5.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "8K UHD",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Black,
                                color = HdrGold
                            )
                        }
                    } else if (option.quality == DownloadQuality.HDR_ULTRA) {
                        Box(
                            modifier = Modifier
                                .background(NeonCyan.copy(alpha = 0.18f), RoundedCornerShape(5.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "4K UHD",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Black,
                                color = NeonCyan
                            )
                        }
                    }
                }
                Text(
                    text = option.description.ifBlank { option.quality.description },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 11.sp
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Text(
                text = if (option.sizeBytes > 0L) FormatUtils.formatBytes(option.sizeBytes) else option.tier.shortBadge,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = if (isSelected) NeonCyan else Color.White.copy(alpha = 0.78f)
            )
        }
    }
}

@Composable
private fun SourceSpecPill(
    label: String,
    tint: Color,
    isHighlighted: Boolean = false
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .background(
                if (isHighlighted) tint.copy(alpha = 0.16f) else ObsidianSurface,
                RoundedCornerShape(7.dp)
            )
            .border(1.dp, tint.copy(alpha = if (isHighlighted) 0.65f else 0.35f), RoundedCornerShape(7.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        if (isHighlighted) {
            Icon(Icons.Default.Bolt, contentDescription = null, tint = tint, modifier = Modifier.size(11.dp))
            Spacer(modifier = Modifier.width(2.dp))
        }
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (isHighlighted) tint else Color.White,
            maxLines = 1
        )
    }
}

@Composable
private fun QualityOptionRow(
    quality: DownloadQuality,
    isSelected: Boolean,
    fileSize: Long,
    onSelect: () -> Unit
) {
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) NeonCyan else ObsidianCardBorder,
        animationSpec = tween(200),
        label = "quality_border"
    )
    val bgColor by animateColorAsState(
        targetValue = if (isSelected) NeonCyan.copy(alpha = 0.13f) else ObsidianSurfaceVariant,
        animationSpec = tween(200),
        label = "quality_bg"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable { onSelect() }
            .testTag("quality_option_${quality.name}"),
        color = bgColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = quality.label,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (isSelected) NeonCyan else Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .background(
                                if (isSelected) NeonCyan.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.1f),
                                RoundedCornerShape(6.dp)
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = quality.badge,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (isSelected) NeonCyan else Color.White.copy(alpha = 0.8f)
                        )
                    }
                }
                Text(
                    text = quality.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.6f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 11.sp
                )
            }

            if (fileSize > 0) {
                Text(
                    text = FormatUtils.formatBytes(fileSize),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (isSelected) NeonCyan else Color.White.copy(alpha = 0.7f)
                )
            }
        }
    }
}
