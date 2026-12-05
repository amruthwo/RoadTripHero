// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.amruthwo.roadtriphero.core.TripInfo
import io.github.amruthwo.roadtriphero.core.TripText
import java.util.Date

/** The 10-second "Are we there yet?" card on tablets: how much longer, and a car driving along a road. */
@Composable
internal fun TripOverlay(info: TripInfo, receivedAtElapsed: Long, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // Count down from when HQ last reported, so the numbers don't look stale between updates.
    val sinceReport = ((SystemClock.elapsedRealtime() - receivedAtElapsed) / 1000).coerceAtLeast(0)
    val seconds = (info.remainingSeconds - sinceReport).coerceAtLeast(0)
    val arrive = DateFormat.getTimeFormat(context).format(Date(System.currentTimeMillis() + seconds * 1000))
    val almost = info.remainingMeters < 400 || seconds < 120

    val car = remember { Animatable(0f) }
    LaunchedEffect(info.progress) { car.animateTo(info.progress, tween(1600, easing = FastOutSlowInEasing)) }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(24.dp).widthIn(max = 720.dp).fillMaxWidth()
                .clip(RoundedCornerShape(36.dp))
                .background(Brush.linearGradient(listOf(Kid.Teal, Kid.Purple)))
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Are we there yet?", color = Color.White.copy(alpha = 0.85f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            when {
                info.waitingForGps -> Text("HQ is finding where we are…", color = Color.White, fontSize = 34.sp,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                almost -> Text("Almost there!", color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Bold)
                else -> Text("Not yet! ${TripText.duration(seconds).replaceFirstChar { it.uppercase() }}",
                    color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
            if (!info.waitingForGps) {
                Text(
                    "${TripText.distance(info.remainingMeters, info.useMiles).replaceFirstChar { it.uppercase() }} to ${info.destination}" +
                        if (almost) "" else " · arriving around $arrive",
                    color = Color.White, fontSize = 20.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Road(car.value, Modifier.fillMaxWidth().height(84.dp).padding(top = 8.dp))
            }
            Text("Tap to close", color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
        }
    }
}

/** A road with a dashed centre line, the car at [progress], and a flag at the end. */
@Composable
private fun Road(progress: Float, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val carSize = 56.dp
        val flagSize = 44.dp
        val roadH = 26.dp
        Canvas(Modifier.fillMaxWidth().height(roadH).align(Alignment.CenterStart)) {
            val y = size.height / 2
            drawLine(Kid.Ink, Offset(0f, y), Offset(size.width, y), strokeWidth = size.height, cap = StrokeCap.Round)
            drawLine(
                Kid.Yellow, Offset(size.height / 2, y), Offset(size.width - size.height / 2, y), strokeWidth = 4.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(18.dp.toPx(), 12.dp.toPx())), cap = StrokeCap.Round,
            )
        }
        Icon(Icons.Filled.Flag, "Destination", tint = Kid.Yellow,
            modifier = Modifier.size(flagSize).align(Alignment.CenterEnd).offset(y = (-22).dp))
        val travel = maxWidth - carSize - flagSize / 2
        Box(
            Modifier.offset(x = travel * progress.coerceIn(0f, 1f)).size(carSize).align(Alignment.CenterStart)
                .clip(CircleShape).background(Kid.Red),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.DirectionsCar, "Our car", tint = Color.White, modifier = Modifier.size(36.dp)) }
    }
}
