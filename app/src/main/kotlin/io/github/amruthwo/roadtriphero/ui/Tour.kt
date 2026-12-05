// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import io.github.amruthwo.roadtriphero.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** "Don't put Road Trip Hero to sleep": Android's battery optimization can stop HQ or a tablet mid-trip. */
object BatteryOptimization {
    fun isOff(context: Context): Boolean =
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(context.packageName)

    /** Android's own "Let app always run in background?" prompt, or the settings list if that's missing. */
    fun ask(context: Context) {
        try {
            context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")))
        } catch (e: ActivityNotFoundException) {
            runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
    }
}

/** Whether battery optimization is off, re-read every second (the answer comes back from another screen). */
@Composable
fun batteryOptimizationOff(): Boolean {
    val context = LocalContext.current
    var off by remember { mutableStateOf(BatteryOptimization.isOff(context)) }
    LaunchedEffect(Unit) { while (true) { off = BatteryOptimization.isOff(context); delay(1_000) } }
    return off
}

/** For settings screens: shown only while Android may still put the app to sleep. */
@Composable
fun BatteryReminder(text: String) {
    val context = LocalContext.current
    if (batteryOptimizationOff()) return
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("🔋 Battery saver may stop Road Trip Hero", style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            Button({ BatteryOptimization.ask(context) }) { Text("Allow running in the background") }
        }
    }
}

/** One tour card: a screenshot ([image], cropped and highlighted) when there is one, else a big [emoji]. */
data class TourPage(val emoji: String, val title: String, val text: String, val image: Int? = null, val battery: Boolean = false)

val hqTour = listOf(
    TourPage("👋", "Welcome to Road Trip Hero",
        "This phone is HQ. It holds the videos and plays them in sync on every tablet in the car, with no internet needed. " +
            "Here's a quick look around.", R.drawable.tour_hq_welcome),
    TourPage("📚", "Library",
        "Add a folder of videos (its subfolders stay as folders) or single videos. Search finds anything. " +
            "Trip Prep makes copies that play on every tablet and iPad.", R.drawable.tour_hq_library),
    TourPage("📶", "Devices",
        "Start the car Wi-Fi and scan its QR code on each tablet. Give each screen a role: Navigator picks and controls " +
            "videos, Passenger can play and pause, Car Seat is locked. A tablet can watch its own show or stick to certain " +
            "folders. iPads just open a web page: there's a QR code for that too.", R.drawable.tour_hq_devices),
    TourPage("🎬", "Remote",
        "Play, pause and skip for everyone, set the volume on every screen, and line up what's next. " +
            "Turn on \"Play audio on this phone\" to hear it through the car stereo.", R.drawable.tour_hq_remote),
    TourPage("🛣️", "On the road",
        "Three buttons on the Remote tab. Message pops a note like \"Snack time!\" on every screen. Rest stop pauses " +
            "everything, saves your spot and picks up where you left off. Quiet time pauses and darkens every screen, " +
            "now, after this video, or on a timer.", R.drawable.tour_hq_road),
    TourPage("🏁", "Are we there yet?",
        "Set a destination on the Remote tab (search, or share a place from your maps app). The tablets get a flag " +
            "button that shows how much longer, with a little car on the road, so you don't have to answer.",
        R.drawable.tour_hq_eta),
    TourPage("🎮", "Games",
        "Car Bingo, trivia, License Plate Hunt, coloring and more. Kids join from their tablets; the shows pause and " +
            "carry on afterwards. Switch on \"I'm playing too\" to join in.", R.drawable.tour_hq_games),
    TourPage("⚙️", "Settings",
        "Timing for the car stereo, updates for every tablet straight from this phone, a new name for HQ, and this tour " +
            "again whenever you want it.", R.drawable.tour_hq_settings),
    TourPage("🔋", "Keep HQ running",
        "Android may put apps to sleep to save battery, which would stop the videos mid-trip. " +
            "Let Road Trip Hero run in the background.", battery = true),
)

val tabletTour = listOf(
    TourPage("📺", "This tablet is a screen",
        "The HQ phone picks what plays. On the car Wi-Fi this tablet finds HQ by itself and plays in sync with the others. " +
            "Tap the screen for the controls.", R.drawable.tour_tab_screen),
    TourPage("👆", "What it can do",
        "HQ gives it a role. Navigator browses, searches and controls the show. Passenger can play and pause. " +
            "Car Seat ignores touches: hold the lock in the corner, then slide, to unlock. Games pop up when someone starts one.",
        R.drawable.tour_tab_roles),
    TourPage("⚙️", "For grown-ups",
        "The small gear in the corner has HQ's address (if it can't find HQ), updates, and this tour. " +
            "With Bluetooth headphones, a headphones button lets you fix the sound timing.", R.drawable.tour_tab_settings),
    TourPage("🔋", "Keep it running",
        "Android may put apps to sleep to save battery, which would stop the video. " +
            "Let Road Trip Hero run in the background.", battery = true),
)

/** A swipe-through tour, full screen. [onDone] runs on Skip or at the end. */
@Composable
fun Tour(pages: List<TourPage>, onDone: () -> Unit) {
    val context = LocalContext.current
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    val batteryOff = batteryOptimizationOff()
    val last = pager.currentPage == pages.lastIndex
    BackHandler { if (pager.currentPage > 0) scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } else onDone() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { i ->
                val p = pages[i]
                val words: @Composable (Alignment.Horizontal, TextAlign) -> Unit = { align, textAlign ->
                    Column(horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (p.image == null) Text(p.emoji, fontSize = 72.sp)
                        Text(if (p.image != null) "${p.emoji}  ${p.title}" else p.title,
                            style = MaterialTheme.typography.headlineSmall, textAlign = textAlign)
                        Text(p.text, style = MaterialTheme.typography.bodyLarge, textAlign = textAlign)
                        if (p.battery) {
                            if (batteryOff) Text("✓ All set: it won't be put to sleep.", style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary)
                            else FilledTonalButton({ BatteryOptimization.ask(context) }) { Text("Allow running in the background") }
                        }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                    val wide = maxWidth > maxHeight && maxWidth >= 600.dp
                    val imageMax = maxHeight * 0.55f
                    when {
                        // Landscape tablets: picture on the left, words on the right.
                        p.image != null && wide -> Row(
                            Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(32.dp),
                        ) {
                            Image(painterResource(p.image), null, Modifier.weight(1.3f).fillMaxHeight(), contentScale = ContentScale.Fit)
                            Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { words(Alignment.Start, TextAlign.Start) }
                        }
                        p.image != null -> Column(
                            Modifier.fillMaxSize().widthIn(max = 560.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
                        ) {
                            Image(painterResource(p.image), null, Modifier.fillMaxWidth().heightIn(max = imageMax),
                                contentScale = ContentScale.Fit)
                            Box(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                                words(Alignment.CenterHorizontally, TextAlign.Center)
                            }
                        }
                        else -> Box(Modifier.widthIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                            words(Alignment.CenterHorizontally, TextAlign.Center)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { if (!last) TextButton(onDone) { Text("Skip") } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pages.indices.forEach { i ->
                        Box(Modifier.size(8.dp).clip(CircleShape).background(
                            if (i == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
                    }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Button({ if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }) {
                        Text(if (last) "Done" else "Next")
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
