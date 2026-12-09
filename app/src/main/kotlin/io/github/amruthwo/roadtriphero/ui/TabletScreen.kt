// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import android.app.Activity
import android.os.SystemClock
import io.github.amruthwo.roadtriphero.core.GameAction
import io.github.amruthwo.roadtriphero.core.GameActionType
import io.github.amruthwo.roadtriphero.core.GamePhase
import io.github.amruthwo.roadtriphero.ui.games.GamePicker
import io.github.amruthwo.roadtriphero.ui.games.GameScreen
import io.github.amruthwo.roadtriphero.ui.games.JoinPrompt
import androidx.compose.material.icons.filled.SportsEsports
import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.BluetoothAudio
import io.github.amruthwo.roadtriphero.cleanHost
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import io.github.amruthwo.roadtriphero.R
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import io.github.amruthwo.roadtriphero.BuildConfig
import io.github.amruthwo.roadtriphero.Prefs
import io.github.amruthwo.roadtriphero.core.AudioMode
import io.github.amruthwo.roadtriphero.core.Command
import io.github.amruthwo.roadtriphero.core.CommandAction
import io.github.amruthwo.roadtriphero.core.Ports
import io.github.amruthwo.roadtriphero.core.Role
import io.github.amruthwo.roadtriphero.core.Status
import io.github.amruthwo.roadtriphero.player.SyncedPlayer
import io.github.amruthwo.roadtriphero.tablet.Tablet
import io.github.amruthwo.roadtriphero.util.Battery
import io.github.amruthwo.roadtriphero.util.HeadphoneMonitor
import io.github.amruthwo.roadtriphero.util.setMediaVolume
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

@Composable
fun TabletRoot(activity: Activity, onLeaveTablet: () -> Unit) {
    val context = LocalContext.current
    val conn by Tablet.conn.collectAsState()
    val state by Tablet.state.collectAsState()
    val config by Tablet.config.collectAsState()
    val welcome by Tablet.welcome.collectAsState()
    val blocked by Tablet.blocked.collectAsState()
    val notice by Tablet.notice.collectAsState()
    val role = config.role

    val player = remember { SyncedPlayer(context, Tablet::serverNowOrNull, Tablet::mediaBaseUrl) }
    val headphones = remember { HeadphoneMonitor(context) }
    val hasHeadphones by headphones.connected.collectAsState()
    val bluetooth by headphones.bluetooth.collectAsState()
    var btOffset by remember { mutableIntStateOf(Prefs.btAudioOffsetMs) }
    var showBtTiming by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        Tablet.start(context)
        onDispose {
            Tablet.statusProvider = null
            player.release()
            headphones.release()
        }
    }
    LaunchedEffect(state) { player.setState(state) }

    // Audio: HQ decides the level; the device decides whether it's audible (headphones).
    val audible = when (config.audioMode) {
        AudioMode.SPEAKER -> true
        AudioMode.MUTED -> false
        AudioMode.HEADPHONES_ONLY -> hasHeadphones
    }
    LaunchedEffect(config, audible, bluetooth, btOffset) {
        player.audioOffsetMs = config.audioOffsetMs + if (bluetooth) btOffset else 0
        player.volume = if (audible) 1f else 0f
        if (audible) setMediaVolume(context, config.volume)
    }

    // Status reports: snapshot on the main thread (ExoPlayer is single-threaded), send from the network thread.
    LaunchedEffect(Unit) {
        while (true) {
            val (battery, charging) = Battery.read(context)
            val snap = Status(
                batteryPercent = battery, charging = charging, positionMs = player.exo.currentPosition,
                syncErrorMs = player.syncErrorMs.roundToInt(), playbackSpeed = player.speed,
                buffering = player.buffering, clockRttMs = Tablet.clock.bestRttNs.takeIf { it != Long.MAX_VALUE }?.let { it / 1e6f } ?: -1f,
                audible = player.volume > 0f,
            )
            Tablet.statusProvider = { snap }
            delay(500)
        }
    }

    KeepScreenOnImmersive(activity)
    ScreenPinning(activity, enabled = role.touchLocked)

    var showSettings by remember { mutableStateOf(false) }
    var touring by remember { mutableStateOf(!Prefs.tabletTourSeen) }
    var showBrowse by remember { mutableStateOf(false) }
    LaunchedEffect(role) { if (!role.canBrowse) showBrowse = false }
    var carSeatUnlocked by remember { mutableStateOf(false) }
    LaunchedEffect(role) { carSeatUnlocked = false }
    val locked = role.touchLocked && !carSeatUnlocked
    val trip by Tablet.trip.collectAsState()
    val game by Tablet.game.collectAsState()
    var pickingGame by remember { mutableStateOf(false) }
    var declinedLobby by remember { mutableStateOf("") }
    var closedGame by remember { mutableStateOf("") }
    LaunchedEffect(game.kind) { if (game.kind == null) declinedLobby = "" }
    var tripShownAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(tripShownAt) {
        if (tripShownAt > 0) { delay(10_000); tripShownAt = 0 }
    }
    LaunchedEffect(trip.active) { if (!trip.active) tripShownAt = 0 }

    // Back closes the browser; it never leaves the player (settings has the exit).
    BackHandler(enabled = true) { showBrowse = false }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val connected = conn == Tablet.Conn.CONNECTED
        val exo = player.exo
        if (state.media != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        this.player = exo
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        when {
            !connected -> WaitingScreen("Looking for HQ…", "Connect to the phone's hotspot. ${Prefs.deviceName} will find HQ by itself.")
            blocked -> WaitingScreen("Something else is on", "This one isn't for ${config.name}. Back soon!",
                onGames = if (role.canStartGames) ({ pickingGame = true }) else null)
            state.media == null -> WaitingScreen("Ready!",
                if (state.channel.isNotEmpty()) "Pick a show of your own!\nThis tablet is ${config.name}."
                else "Waiting for HQ to pick a show.\nThis tablet is ${config.name}.",
                onGames = if (role.canStartGames) ({ pickingGame = true }) else null)
        }

        if (locked) {
            CarSeatLock(onUnlocked = { carSeatUnlocked = true })
        } else {
            KidControls(
                role = if (role.touchLocked) Role.PASSENGER else role,
                player = player,
                playing = state.playing,
                hasMedia = state.media != null && connected,
                title = state.media?.title?.let { if (state.channel.isNotEmpty()) "⭐ $it" else it },
                durationMs = state.media?.durationMs ?: 0,
                onSettings = { showSettings = true },
                onBrowse = { showBrowse = true },
                onIdle = { if (role.touchLocked) carSeatUnlocked = false },
                alwaysVisible = !connected || state.media == null,
                // Car Seat never gets it, even when unlocked (role stays CAR_SEAT for this check).
                onAreWeThereYet = if (trip.active && connected && role.seesEta) ({ tripShownAt = SystemClock.elapsedRealtime() }) else null,
                onGames = if (connected && role.canStartGames) ({ pickingGame = true }) else null,
                onBluetoothTiming = if (bluetooth && hasMediaFor(state, connected)) ({ showBtTiming = true }) else null,
            )
        }
        // Games: picker (Navigator), "join?" prompt (anyone who can play), and the game itself for players.
        val me = Prefs.deviceId
        val inGame = game.kind != null && game.players.any { it.id == me }
        val lobbyKey = "${game.hostId}:${game.kind}"
        when {
            pickingGame && connected && role.canStartGames -> GamePicker(
                onPick = { Tablet.send(GameAction(GameActionType.OPEN, it)); pickingGame = false },
                onClose = { pickingGame = false },
                tally = game.tally,
            )
            inGame && connected && closedGame != "fin:${game.epoch}" -> GameScreen(
                state = game, myId = me, mayRun = role.canStartGames, serverNowNs = Tablet::serverNowOrNull,
                onAction = { Tablet.send(it) }, onClose = { closedGame = "fin:${game.epoch}" },
            )
            game.kind != null && game.phase == GamePhase.LOBBY && !inGame && connected && role.canPlayGames && declinedLobby != lobbyKey ->
                JoinPrompt(game, onJoin = { Tablet.send(GameAction(GameActionType.JOIN)) }, onSkip = { declinedLobby = lobbyKey })
        }
        if (tripShownAt > 0 && trip.active) TripOverlay(trip, Tablet.tripReceivedAt, onDismiss = { tripShownAt = 0 })

        if (config.showSyncStats) SyncStats(player)
        if (showBrowse && connected) BrowsePanel(onClose = { showBrowse = false })
        if (connected) NoticeOverlay(notice, activity)
        if (touring) Tour(tabletTour, onDone = { Prefs.tabletTourSeen = true; touring = false })
    }

    if (showBtTiming) {
        BluetoothTimingDialog(btOffset, onChange = { btOffset = it; Prefs.btAudioOffsetMs = it }, onDismiss = { showBtTiming = false })
    }
    if (showSettings) {
        TabletSettingsDialog(
            hqApkUrl = welcome?.takeIf { it.hqVersionCode > BuildConfig.VERSION_CODE && connected(conn) }
                ?.let { "http://${Tablet.host.value}:${Ports.MEDIA}/apk" },
            hqVersion = welcome?.hqVersionName,
            onDismiss = { showSettings = false },
            onLeave = { showSettings = false; onLeaveTablet() },
            onTour = { showSettings = false; touring = true },
        )
    }
}

private fun connected(c: Tablet.Conn) = c == Tablet.Conn.CONNECTED

@Composable
private fun KeepScreenOnImmersive(activity: Activity) {
    DisposableEffect(Unit) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val ctl = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctl.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            ctl.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

/** Car Seat mode pins the screen so little hands can't press Home or Back. Android asks once to confirm. */
@Composable
private fun ScreenPinning(activity: Activity, enabled: Boolean) {
    LaunchedEffect(enabled) {
        val am = activity.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val pinned = if (Build.VERSION.SDK_INT >= 23) am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE else false
        runCatching {
            if (enabled && !pinned) activity.startLockTask()
            if (!enabled && pinned) activity.stopLockTask()
        }
    }
}

@Composable
private fun WaitingScreen(title: String, subtitle: String, onGames: (() -> Unit)? = null) {
    Box(
        Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Kid.Teal, Kid.Purple))),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Box(
                Modifier.size(width = 200.dp, height = 170.dp).clip(RoundedCornerShape(40.dp)).background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                Image(painterResource(R.drawable.rth_logo), "Road Trip Hero", Modifier.size(width = 160.dp, height = 135.dp))
            }
            Spacer(Modifier.height(20.dp))
            Text(title, color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(subtitle, color = Color.White.copy(alpha = 0.9f), fontSize = 20.sp, textAlign = TextAlign.Center)
            if (onGames != null) {
                Spacer(Modifier.height(28.dp))
                Row(
                    Modifier.clip(RoundedCornerShape(40.dp)).background(Kid.Red).clickable(onClick = onGames)
                        .padding(horizontal = 30.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.SportsEsports, null, tint = Kid.Ink, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Games", color = Kid.Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun KidButton(icon: ImageVector, label: String, color: Color, size: Dp, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(if (enabled) color else color.copy(alpha = 0.4f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = Kid.Ink, modifier = Modifier.size(size * 0.6f))
    }
}

@Composable
private fun KidControls(
    role: Role,
    player: SyncedPlayer,
    playing: Boolean,
    hasMedia: Boolean,
    title: String?,
    durationMs: Long,
    onSettings: () -> Unit,
    onBrowse: () -> Unit,
    onIdle: () -> Unit,
    alwaysVisible: Boolean,
    onAreWeThereYet: (() -> Unit)? = null,
    onGames: (() -> Unit)? = null,
    onBluetoothTiming: (() -> Unit)? = null,
) {
    var visible by remember { mutableStateOf(false) }
    var lastTouch by remember { mutableLongStateOf(0L) }
    fun touch() { visible = true; lastTouch = System.currentTimeMillis() }
    LaunchedEffect(visible, lastTouch) {
        if (visible) {
            delay(5_000)
            visible = false
            onIdle()
        }
    }
    val show = visible || alwaysVisible

    Box(
        Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { if (visible) visible = false else touch() }) }
    ) {
        AnimatedVisibility(show, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize().background(if (hasMedia) Color.Black.copy(alpha = 0.45f) else Color.Transparent)) {
                // A phone held upright is narrow: smaller top buttons, and the title goes below them.
                val narrow = maxWidth < 600.dp
                val topSize = if (narrow) 48.dp else 56.dp
                val plainSize = if (narrow) 42.dp else 48.dp
                Row(
                    Modifier.align(Alignment.TopEnd).padding(if (narrow) 12.dp else 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (narrow) 8.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    onGames?.let { open ->
                        KidButton(Icons.Filled.SportsEsports, "Games", Kid.Red, topSize) { visible = false; open() }
                    }
                    onAreWeThereYet?.let { show ->
                        KidButton(Icons.Filled.Flag, "Are we there yet?", Kid.Yellow, topSize) { visible = false; show() }
                    }
                    if (role.canBrowse && hasMedia) {
                        KidButton(Icons.Filled.BookmarkAdd, "Bookmark this spot", Kid.Purple, topSize) {
                            touch(); Tablet.send(Command(CommandAction.BOOKMARK_ADD))
                        }
                    }
                    if (role.canBrowse) {
                        KidButton(Icons.AutoMirrored.Filled.List, "Videos", Kid.Teal, topSize) { onBrowse() }
                    }
                    // Small and plain, for grown-ups: Bluetooth timing (only with Bluetooth audio) and settings.
                    onBluetoothTiming?.let { open ->
                        Box(
                            Modifier.size(plainSize).clip(CircleShape).background(Color.White.copy(alpha = 0.2f)).clickable { visible = false; open() },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Filled.BluetoothAudio, "Bluetooth audio timing", tint = Color.White) }
                    }
                    Box(
                        Modifier.size(plainSize).clip(CircleShape).background(Color.White.copy(alpha = 0.2f)).clickable { onSettings() },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Settings, "Settings", tint = Color.White) }
                }

                if (hasMedia) {
                    title?.let {
                        Text(it, color = Color.White, fontSize = if (narrow) 18.sp else 22.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.align(Alignment.TopStart)
                                .padding(start = 24.dp, end = 24.dp, top = if (narrow) 12.dp + topSize + 16.dp else 24.dp)
                                .fillMaxWidth(if (narrow) 1f else 0.8f),
                            maxLines = if (narrow) 2 else 1, overflow = TextOverflow.Ellipsis)
                    }
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        // Five buttons in a row: play/pause plus four at 70%. Fit the height and the width.
                        val gap = if (maxWidth < 600.dp) 10.dp else 20.dp
                        val fitWidth = (maxWidth - 32.dp - gap * 4) / (1f + 4 * 0.7f)
                        val big = minOf(maxHeight * 0.3f, 140.dp, fitWidth).coerceAtLeast(48.dp)
                        val small = big * 0.7f
                        Row(
                            Modifier.align(Alignment.Center),
                            horizontalArrangement = Arrangement.spacedBy(gap),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (role.canSeek) {
                                KidButton(Icons.Filled.SkipPrevious, "Previous", Kid.Teal, small) { touch(); Tablet.send(Command(CommandAction.PREVIOUS)) }
                                KidButton(Icons.Filled.Replay10, "Back 10 seconds", Kid.Purple, small) {
                                    touch(); Tablet.send(Command(CommandAction.SEEK, positionMs = (player.exo.currentPosition - 10_000).coerceAtLeast(0)))
                                }
                            }
                            if (role.canPlayPause) {
                                KidButton(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pause" else "Play", Kid.Yellow, big) {
                                    touch(); Tablet.send(Command(if (playing) CommandAction.PAUSE else CommandAction.PLAY))
                                }
                            }
                            if (role.canSeek) {
                                KidButton(Icons.Filled.Forward10, "Forward 10 seconds", Kid.Purple, small) {
                                    touch(); Tablet.send(Command(CommandAction.SEEK, positionMs = player.exo.currentPosition + 10_000))
                                }
                                KidButton(Icons.Filled.SkipNext, "Next", Kid.Teal, small) { touch(); Tablet.send(Command(CommandAction.NEXT)) }
                            }
                        }
                    }
                    if (role.canSeek && durationMs > 0) {
                        var pos by remember { mutableLongStateOf(player.exo.currentPosition) }
                        var drag by remember { mutableStateOf<Float?>(null) }
                        LaunchedEffect(Unit) { while (true) { pos = player.exo.currentPosition; delay(250) } }
                        Row(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(formatTime(drag?.let { (it * durationMs).toLong() } ?: pos), color = Color.White, fontSize = 18.sp)
                            Slider(
                                value = drag ?: (pos.toFloat() / durationMs).coerceIn(0f, 1f),
                                onValueChange = { touch(); drag = it },
                                onValueChangeFinished = {
                                    drag?.let { Tablet.send(Command(CommandAction.SEEK, positionMs = (it * durationMs).toLong())) }
                                    drag = null
                                },
                                colors = SliderDefaults.colors(thumbColor = Kid.Yellow, activeTrackColor = Kid.Yellow),
                                modifier = Modifier.weight(1f).padding(horizontal = 16.dp).height(56.dp),
                            )
                            Text(formatTime(durationMs), color = Color.White, fontSize = 18.sp)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Car Seat: the screen ignores touches. A grown-up holds the faint lock in the corner for
 * 2 seconds, then slides the knob across to unlock.
 */
@Composable
private fun CarSeatLock(onUnlocked: () -> Unit) {
    var showSlider by remember { mutableStateOf(false) }
    LaunchedEffect(showSlider) { if (showSlider) { delay(8_000); showSlider = false } }
    Box(
        Modifier.fillMaxSize()
            // Swallow every touch.
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        Box(
            Modifier.align(Alignment.TopEnd).padding(12.dp).size(56.dp).alpha(0.35f)
                .pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        val released = withTimeoutOrNull(2_000) { tryAwaitRelease() }
                        if (released == null) showSlider = true
                    })
                },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Lock, "Hold to unlock", tint = Color.White, modifier = Modifier.size(32.dp)) }

        if (showSlider) SlideToUnlock(Modifier.align(Alignment.Center), onUnlocked)
    }
}

@Composable
private fun SlideToUnlock(modifier: Modifier, onUnlocked: () -> Unit) {
    val trackWidth = 320.dp
    val knob = 72.dp
    val density = LocalDensity.current
    val maxPx = with(density) { (trackWidth - knob).toPx() }
    var offsetPx by remember { mutableFloatStateOf(0f) }
    Box(
        modifier.width(trackWidth).height(knob).clip(RoundedCornerShape(knob / 2)).background(Color.White.copy(alpha = 0.25f)),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text("Slide to unlock", color = Color.White, modifier = Modifier.align(Alignment.Center), fontSize = 18.sp)
        Box(
            Modifier.offset { IntOffset(offsetPx.roundToInt(), 0) }.size(knob).clip(CircleShape).background(Kid.Yellow)
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { d -> offsetPx = (offsetPx + d).coerceIn(0f, maxPx) },
                    onDragStopped = { if (offsetPx > maxPx * 0.9f) onUnlocked() else offsetPx = 0f },
                ),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.LockOpen, null, tint = Kid.Ink) }
    }
}

@Composable
private fun SyncStats(player: SyncedPlayer) {
    var text by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            val rtt = Tablet.clock.bestRttNs.takeIf { it != Long.MAX_VALUE }?.let { "%.1f".format(it / 1e6) } ?: "–"
            text = "err %+.0f ms  speed %.4f  rtt %s ms\nseek-lat %.0f  start-lat %.0f  %s".format(
                player.syncErrorMs, player.speed, rtt, player.seekLatencyMs, player.startLatencyMs,
                if (player.buffering) "BUFFERING" else "",
            )
            tick++
            delay(200)
        }
    }
    Box(Modifier.fillMaxSize()) {
        Text(
            text, color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 12.sp,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                .background(Color.Black.copy(alpha = 0.6f)).padding(6.dp),
        )
    }
}

@Composable
private fun TabletSettingsDialog(hqApkUrl: String?, hqVersion: String?, onDismiss: () -> Unit, onLeave: () -> Unit, onTour: () -> Unit) {
    var manual by remember { mutableStateOf(Prefs.manualHqHost.orEmpty()) }
    val host by Tablet.host.collectAsState()
    val conn by Tablet.conn.collectAsState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tablet settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("This tablet: ${Prefs.deviceName}. HQ can rename it.", style = MaterialTheme.typography.bodyMedium)
                Text(if (connected(conn)) "Connected to HQ at $host" else "Not connected", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = manual, onValueChange = { manual = it.trim() }, singleLine = true,
                    label = { Text("HQ address (optional)") },
                    placeholder = { Text("e.g. 192.168.1.24") },
                    supportingText = {
                        Text("Only if it can't find HQ by itself: the numbers from HQ's Settings, no port needed. " +
                            "Tap Done and it tries right away.")
                    },
                )
                BatteryReminder("If Android puts this tablet's app to sleep, the video stops.")
                UpdateSection(hqApkUrl = hqApkUrl, hqVersion = hqVersion)
                TextButton(onClick = onTour) { Text("Show the tour again") }
                OutlinedButton(onClick = { onLeave() }) { Text("Change device type") }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val typed = cleanHost(manual)
                if (typed != Prefs.manualHqHost.orEmpty() || !connected(conn)) {
                    Prefs.manualHqHost = typed
                    Tablet.reconnect()
                }
                onDismiss()
            }) { Text("Done") }
        },
    )
}

private fun hasMediaFor(state: io.github.amruthwo.roadtriphero.core.PlaybackState, connected: Boolean) = connected && state.media != null

/** Bluetooth headphones add a delay; this nudges this tablet's timing while they're connected. */
@Composable
private fun BluetoothTimingDialog(offsetMs: Int, onChange: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bluetooth timing") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Bluetooth headphones can lag. If the sound is behind the car or the other tablets, tap " +
                    "\"Sound earlier\". Only used while Bluetooth audio is connected.", style = MaterialTheme.typography.bodyMedium)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ onChange((offsetMs - 50).coerceAtLeast(-1000)) }, Modifier.weight(1f)) { FitText("Sound earlier") }
                    Text(
                        when { offsetMs < 0 -> "${-offsetMs} ms\nearlier"; offsetMs > 0 -> "$offsetMs ms\nlater"; else -> "0 ms" },
                        fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center,
                    )
                    OutlinedButton({ onChange((offsetMs + 50).coerceAtMost(1000)) }, Modifier.weight(1f)) { FitText("Sound later") }
                }
                if (offsetMs != 0) TextButton({ onChange(0) }) { Text("Reset") }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Done") } },
    )
}
