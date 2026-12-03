package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.engine.DeviceHardwareCapabilities
import com.example.data.engine.EffectiveRenderTier
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.HdrGold
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonMagenta
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.UltraPurple

/**
 * Adaptive All-Device Ultra Video Engine Dashboard Banner.
 * Uses drawWithCache for background grid/radial shaders and disables continuous animations in Lite Mode
 * so both Redmi 13C / low-RAM devices and 120Hz flagships run at locked native smoothness.
 */
@Composable
fun HeroSpeedBanner(
    deviceCapabilities: DeviceHardwareCapabilities = DeviceHardwareCapabilities(
        supportsHevcHw = true,
        supportsAv1Hw = false,
        supportsH264Hw = true,
        supports8kHwDecode = false,
        supports4kHwDecode = true,
        supportsHdr10 = false,
        recommendedParallelConnections = 4,
        maxCodecSummary = "4K HW • HEVC"
    ),
    isEngineActive: Boolean = false,
    liteMode: Boolean = false,
    effectiveTier: EffectiveRenderTier = deviceCapabilities.effectiveTier,
    modifier: Modifier = Modifier
) {
    val beaconScale: Float
    val borderGlow: Float
    val coreOrbit: Float

    if (liteMode) {
        beaconScale = 1f
        borderGlow = 0.72f
        coreOrbit = -45f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "ultra_engine_anim")
        beaconScale = infiniteTransition.animateFloat(
            initialValue = 0.86f,
            targetValue = 1.24f,
            animationSpec = infiniteRepeatable(
                animation = tween(if (isEngineActive) 550 else 1000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "beacon_scale"
        ).value
        borderGlow = infiniteTransition.animateFloat(
            initialValue = 0.42f,
            targetValue = 0.90f,
            animationSpec = infiniteRepeatable(
                animation = tween(1700, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "border_glow"
        ).value
        coreOrbit = infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(if (isEngineActive) 1500 else 4200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "core_orbit"
        ).value
    }

    val tierBadgeLabel = when (effectiveTier) {
        EffectiveRenderTier.LITE -> "LITE SAFE"
        EffectiveRenderTier.BALANCED -> "BALANCED"
        EffectiveRenderTier.ULTRA -> "4K 120"
    }

    val connections = when (effectiveTier) {
        EffectiveRenderTier.LITE -> 2
        EffectiveRenderTier.BALANCED -> 3
        EffectiveRenderTier.ULTRA -> 4
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .border(
                width = 1.3.dp,
                brush = Brush.horizontalGradient(
                    listOf(
                        NeonCyan.copy(alpha = borderGlow),
                        ElectricBlue.copy(alpha = borderGlow * 0.85f),
                        NeonMagenta.copy(alpha = borderGlow * 0.80f)
                    )
                ),
                shape = RoundedCornerShape(22.dp)
            )
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF0A152C),
                        Color(0xFF070C1A),
                        Color(0xFF160B24)
                    )
                )
            )
            .testTag("ultra_engine_dashboard")
    ) {
        // Cached grid + radial accents built only once per size change
        Spacer(
            modifier = Modifier
                .matchParentSize()
                .drawWithCache {
                    val step = 24.dp.toPx()
                    val gridColor = Color.White.copy(alpha = 0.045f)
                    val cyanGlowBrush = Brush.radialGradient(
                        colors = listOf(NeonCyan.copy(alpha = 0.22f), Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.16f),
                        radius = (size.width * 0.45f).coerceAtLeast(1f)
                    )
                    val magentaGlowBrush = Brush.radialGradient(
                        colors = listOf(NeonMagenta.copy(alpha = 0.18f), Color.Transparent),
                        center = Offset(size.width * 0.12f, size.height * 0.88f),
                        radius = (size.width * 0.45f).coerceAtLeast(1f)
                    )
                    onDrawBehind {
                        var x = 0f
                        while (x < size.width) {
                            drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                            x += step
                        }
                        var y = 0f
                        while (y < size.height) {
                            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                            y += step
                        }
                        drawCircle(
                            brush = cyanGlowBrush,
                            radius = size.width * 0.45f,
                            center = Offset(size.width * 0.88f, size.height * 0.16f)
                        )
                        drawCircle(
                            brush = magentaGlowBrush,
                            radius = size.width * 0.45f,
                            center = Offset(size.width * 0.12f, size.height * 0.88f)
                        )
                    }
                }
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            // Top Badges Row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(HdrGold.copy(alpha = 0.15f), RoundedCornerShape(50))
                        .border(1.dp, HdrGold.copy(alpha = 0.72f), RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("badge_8k_engine")
                ) {
                    Box(
                        modifier = Modifier
                            .background(
                                Brush.horizontalGradient(
                                    if (liteMode) listOf(SuccessGreen, NeonCyan) else listOf(HdrGold, NeonMagenta)
                                ),
                                RoundedCornerShape(4.dp)
                            )
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = tierBadgeLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Black),
                            color = Color(0xFF040914),
                            fontSize = 9.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "ALL-DEVICE ULTRA ENGINE",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = HdrGold,
                        letterSpacing = 0.5.sp,
                        fontSize = 10.sp
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(
                            if (isEngineActive) SuccessGreen.copy(alpha = 0.16f) else NeonCyan.copy(alpha = 0.14f),
                            CircleShape
                        )
                        .border(
                            1.dp,
                            if (isEngineActive) SuccessGreen.copy(alpha = 0.75f) else NeonCyan.copy(alpha = 0.55f),
                            CircleShape
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .scale(beaconScale)
                            .alpha(borderGlow)
                            .background(if (isEngineActive) SuccessGreen else NeonCyan, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isEngineActive) "Processing" else "${connections}x Turbo Ready",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isEngineActive) SuccessGreen else NeonCyan,
                        fontSize = 10.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Main Title + Futuristic Engine Core
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "TikSave Universal Saver",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.4).sp
                        ),
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = if (liteMode) {
                            "Lite Anti-Freeze Mode • Smooth on Redmi & All RAM"
                        } else {
                            "Genuine 4K 120FPS • 8K • HDR + Loud Sound Muxer"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Box(
                    modifier = Modifier.size(54.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val inset = 3.dp.toPx()
                        val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                        drawArc(
                            brush = Brush.sweepGradient(
                                listOf(NeonCyan, NeonMagenta, HdrGold, NeonCyan)
                            ),
                            startAngle = coreOrbit,
                            sweepAngle = 250f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = UltraPurple.copy(alpha = 0.55f),
                            startAngle = -coreOrbit * 1.4f,
                            sweepAngle = 140f,
                            useCenter = false,
                            topLeft = Offset(inset * 2.4f, inset * 2.4f),
                            size = Size(size.width - inset * 4.8f, size.height - inset * 4.8f),
                            style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (liteMode) "ALL" else "120",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.White,
                            lineHeight = 12.sp
                        )
                        Text(
                            text = if (liteMode) "DEV" else "FPS+",
                            fontSize = 7.sp,
                            fontWeight = FontWeight.Bold,
                            color = NeonCyan,
                            letterSpacing = 0.6.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Hardware & Engine Telemetry Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EngineTelemetryChip(
                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                    text = "Original Loud +6dB",
                    tint = SuccessGreen
                )
                EngineTelemetryChip(
                    icon = Icons.Default.Memory,
                    text = deviceCapabilities.maxCodecSummary,
                    tint = NeonCyan
                )
                EngineTelemetryChip(
                    icon = Icons.Default.Bolt,
                    text = "${connections}x Parallel Range",
                    tint = HdrGold
                )
                EngineTelemetryChip(
                    icon = Icons.Default.GraphicEq,
                    text = "Lossless V+A Mux",
                    tint = NeonMagenta
                )
                EngineTelemetryChip(
                    icon = Icons.Default.SdStorage,
                    text = "Zero-Dup Storage",
                    tint = SuccessGreen
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            Spacer(modifier = Modifier.height(10.dp))

            // Authentic Quality Guarantee Row
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("All Devices", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.92f), fontWeight = FontWeight.Medium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Zero Freeze", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.92f), fontWeight = FontWeight.Medium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = HdrGold, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("No Watermark", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.92f), fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun EngineTelemetryChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    tint: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .background(ObsidianSurfaceVariant, RoundedCornerShape(8.dp))
            .border(1.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
