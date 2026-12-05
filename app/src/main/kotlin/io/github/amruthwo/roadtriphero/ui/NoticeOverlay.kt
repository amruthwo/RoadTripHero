// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.amruthwo.roadtriphero.core.Notice
import io.github.amruthwo.roadtriphero.core.NoticeKind
import kotlinx.coroutines.delay

/** How long a message from HQ stays up. */
private const val MESSAGE_MS = 10_000L

/**
 * HQ's full-screen moments: a quick message, a rest stop, or quiet time (dark screen, dimmed backlight).
 * Drawn on top of everything, games included.
 */
@Composable
fun NoticeOverlay(notice: Notice, activity: Activity?) {
    var dismissed by remember { mutableLongStateOf(-1L) }
    val blockTouches = Modifier.clickable(remember { MutableInteractionSource() }, indication = null) {}
    when (notice.kind) {
        NoticeKind.NONE -> {}
        NoticeKind.MESSAGE -> {
            LaunchedEffect(notice.id) { delay(MESSAGE_MS); dismissed = notice.id }
            if (dismissed != notice.id) Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
                    .clickable(remember { MutableInteractionSource() }, indication = null) { dismissed = notice.id },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier.padding(24.dp).widthIn(max = 720.dp).clip(RoundedCornerShape(36.dp))
                        .background(Brush.linearGradient(listOf(Kid.Yellow, Kid.Red))).padding(36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (notice.emoji.isNotEmpty()) Text(notice.emoji, fontSize = 80.sp)
                    Text(notice.text, color = Kid.Ink, fontSize = 40.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text("Message from HQ · tap to close", color = Kid.Ink.copy(alpha = 0.7f), fontSize = 16.sp)
                }
            }
        }
        NoticeKind.REST_STOP -> Box(
            Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Kid.Teal, Kid.Purple))).then(blockTouches),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(32.dp)) {
                Text(notice.emoji.ifEmpty { "🚻" }, fontSize = 96.sp)
                Text(notice.text.ifEmpty { "Rest stop!" }, color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Bold)
                Text("Stretch your legs! The show will wait right here.", color = Color.White.copy(alpha = 0.9f), fontSize = 22.sp,
                    textAlign = TextAlign.Center)
            }
        }
        NoticeKind.QUIET -> {
            // Turn the backlight right down while it's dark.
            DisposableEffect(activity) {
                val w = activity?.window
                val before = w?.attributes?.screenBrightness
                w?.attributes = w.attributes.apply { screenBrightness = 0.02f }
                onDispose {
                    w?.attributes = w.attributes.apply {
                        screenBrightness = before ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
                }
            }
            Box(Modifier.fillMaxSize().background(Color.Black).then(blockTouches), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(notice.emoji.ifEmpty { "🌙" }, fontSize = 72.sp, color = Color.White.copy(alpha = 0.35f))
                    Text(notice.text.ifEmpty { "Quiet time" }, color = Color.White.copy(alpha = 0.3f), fontSize = 24.sp)
                }
            }
        }
    }
}
