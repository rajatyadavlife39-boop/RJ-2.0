package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class OrbMode {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

@Composable
fun VoiceOrb(
    mode: OrbMode,
    rmsLevel: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 128.dp
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val onPrimary = MaterialTheme.colorScheme.onPrimary

    val smoothedRms by animateFloatAsState(
        targetValue = rmsLevel.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 420f),
        label = "orb_rms"
    )

    val infinite = rememberInfiniteTransition(label = "orb_loop")
    val pulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_pulse"
    )
    val rotation by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_rotation"
    )

    val cdText = when (mode) {
        OrbMode.IDLE -> "Tap to speak with RJ Assistant"
        OrbMode.LISTENING -> "Listening, tap to stop"
        OrbMode.THINKING -> "RJ is thinking"
        OrbMode.SPEAKING -> "RJ is speaking, tap to stop"
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .semantics { contentDescription = cdText }
            .testTag("voice_orb_button")
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = true, color = primary),
                onClick = onClick
            )
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val baseRadius = this.size.minDimension * 0.29f
            val boost = when (mode) {
                OrbMode.LISTENING -> smoothedRms * this.size.minDimension * 0.14f + pulse * 6.dp.toPx()
                OrbMode.SPEAKING -> (0.35f + 0.65f * pulse) * this.size.minDimension * 0.08f
                OrbMode.THINKING -> pulse * 8.dp.toPx()
                OrbMode.IDLE -> pulse * 4.dp.toPx()
            }

            // Soft outer halo
            val haloColor = when (mode) {
                OrbMode.LISTENING -> primary
                OrbMode.SPEAKING -> secondary
                OrbMode.THINKING -> primary.copy(alpha = 0.85f)
                OrbMode.IDLE -> primary.copy(alpha = 0.55f)
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(haloColor.copy(alpha = 0.36f), Color.Transparent),
                    center = center,
                    radius = (baseRadius * 1.95f) + boost
                ),
                radius = (baseRadius * 1.95f) + boost,
                center = center
            )

            // Secondary harmonic ring
            val ringRadius = baseRadius * 1.32f + boost * 0.65f
            drawCircle(
                color = secondary.copy(alpha = if (mode == OrbMode.IDLE) 0.25f else 0.5f),
                radius = ringRadius,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )

            // Rotating arc for thinking / active listening
            if (mode == OrbMode.THINKING || mode == OrbMode.LISTENING) {
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(primary, secondary, tertiary, primary),
                        center = center
                    ),
                    startAngle = rotation,
                    sweepAngle = 115f,
                    useCenter = false,
                    topLeft = Offset(center.x - ringRadius, center.y - ringRadius),
                    size = androidx.compose.ui.geometry.Size(ringRadius * 2f, ringRadius * 2f),
                    style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Radial equalizer dots reacting to RMS when listening or speaking
            if (mode == OrbMode.LISTENING || mode == OrbMode.SPEAKING) {
                val barCount = 24
                for (i in 0 until barCount) {
                    val angleRad = ((i * 360f / barCount) + rotation * 0.35f) * (PI / 180.0)
                    val wave = ((sin(angleRad * 3.0 + pulse * PI * 2.0) + 1.0) * 0.5).toFloat()
                    val energy = if (mode == OrbMode.LISTENING) (0.25f + smoothedRms * 0.9f) * wave else 0.45f * wave
                    val inner = baseRadius * 1.12f
                    val outer = inner + (4.dp.toPx() + energy * 14.dp.toPx())
                    val start = Offset(
                        center.x + (cos(angleRad) * inner).toFloat(),
                        center.y + (sin(angleRad) * inner).toFloat()
                    )
                    val end = Offset(
                        center.x + (cos(angleRad) * outer).toFloat(),
                        center.y + (sin(angleRad) * outer).toFloat()
                    )
                    drawLine(
                        color = if (i % 2 == 0) primary else secondary,
                        start = start,
                        end = end,
                        strokeWidth = 2.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            // Core studio sphere
            val coreRadius = baseRadius + (if (mode == OrbMode.LISTENING) smoothedRms * 6.dp.toPx() else pulse * 2.dp.toPx())
            drawCircle(
                brush = Brush.linearGradient(
                    colors = when (mode) {
                        OrbMode.SPEAKING -> listOf(secondary, primary)
                        OrbMode.THINKING -> listOf(primary, secondary)
                        else -> listOf(primary, primary.copy(alpha = 0.85f), secondary)
                    },
                    start = Offset(center.x - coreRadius, center.y - coreRadius),
                    end = Offset(center.x + coreRadius, center.y + coreRadius)
                ),
                radius = coreRadius,
                center = center
            )
        }

        Icon(
            imageVector = when (mode) {
                OrbMode.IDLE -> Icons.Rounded.Mic
                OrbMode.LISTENING -> Icons.Rounded.GraphicEq
                OrbMode.THINKING -> Icons.Rounded.GraphicEq
                OrbMode.SPEAKING -> Icons.Rounded.Stop
            },
            contentDescription = null,
            tint = onPrimary,
            modifier = Modifier.size(30.dp)
        )
    }
}
