package org.openekg.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openekg.EcgEngine
import org.openekg.EcgViewModel
import org.openekg.LiveStatus
import org.openekg.RecState
import org.openekg.Screen
import org.openekg.dsp.FmDemodulator
import org.openekg.dsp.SignalQuality
import org.openekg.ui.theme.LocalOekg
import org.openekg.ui.theme.MonoFamily
import java.util.Locale

private data class Tab(val screen: Screen, val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab(Screen.Live, "Record", OIcons.Record),
    Tab(Screen.Recordings, "History", OIcons.History),
    Tab(Screen.Insights, "Insights", OIcons.Insights),
    Tab(Screen.Health, "Profile", OIcons.Profile),
)

@Composable
fun OpenEkgApp(vm: EcgViewModel, micGranted: Boolean, onRequestMic: () -> Unit) {
    val screen = vm.screen
    val t = LocalOekg.current
    val status by vm.engine.status.collectAsState()
    // Leaving the Record tab stops the microphone, so other tabs are locked while a recording is in progress.
    val busy = status.recState != RecState.IDLE

    Scaffold(
        containerColor = t.ground,
        bottomBar = {
            if (TABS.any { it.screen == screen }) {
                Column {
                    HorizontalDivider(color = t.line)
                    NavigationBar(containerColor = t.surface, tonalElevation = 0.dp) {
                        TABS.forEach { tab ->
                            val on = tab.screen == screen
                            NavigationBarItem(
                                selected = on,
                                onClick = { if (!on) vm.navigate(tab.screen) },
                                enabled = on || !busy,
                                icon = { Icon(tab.icon, null, Modifier.size(22.dp)) },
                                label = { Text(tab.label, fontSize = 12.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = t.ink, selectedTextColor = t.ink, indicatorColor = t.psoft,
                                    unselectedIconColor = t.ink2, unselectedTextColor = t.ink2,
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            when (screen) {
                Screen.Health -> TabHeader("Profile") { HeaderIcon(OIcons.Settings, "Settings") { vm.navigate(Screen.Settings) } }
                Screen.Settings -> BackHeader("Settings", onBack = { vm.back() })
                Screen.Lists -> BackHeader("Tags & questions", onBack = { vm.back() })
                else -> Unit   // the other screens draw their own headers
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (screen) {
                    Screen.Live -> LiveScreen(vm, status, micGranted, onRequestMic)
                    Screen.Recordings -> RecordingsScreen(vm)
                    is Screen.Detail -> DetailScreen(vm, screen.id)
                    is Screen.Annotate -> AnnotateScreen(vm, screen.id, screen.afterRecording)
                    Screen.Insights -> InsightsScreen(vm)
                    Screen.Health -> HealthScreen(vm)
                    Screen.Settings -> SettingsScreen(vm)
                    Screen.Lists -> EditListsScreen(vm)
                }
            }
        }
    }
}

@Composable
private fun LiveScreen(vm: EcgViewModel, status: LiveStatus, micGranted: Boolean, onRequestMic: () -> Unit) {
    val settings by vm.settings.collectAsState()
    val t = LocalOekg.current
    var help by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    // A light tick each countdown second, and a firm buzz when recording actually starts —
    // your eyes may be on your hands, not the screen.
    val countdownSec = status.autoStartIn?.let { kotlin.math.ceil(it).toInt() }
    LaunchedEffect(countdownSec) { if (countdownSec != null) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    var lastState by remember { mutableStateOf(status.recState) }
    LaunchedEffect(status.recState) {
        if (status.recState == RecState.RECORDING && (lastState == RecState.IDLE || lastState == RecState.ARMED)) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
        lastState = status.recState
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(60.dp).padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(OIcons.Logo, null, Modifier.size(26.dp, 18.dp), tint = t.record)
            Spacer(Modifier.width(8.dp))
            Text("OpenEKG", Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
            HeaderIcon(OIcons.Settings, "Settings") { vm.navigate(Screen.Settings) }
        }

        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 14.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = signalLabel(status) + (status.heartRate?.let { ", $it beats per minute" } ?: "")
                },
            verticalAlignment = Alignment.Bottom,
        ) {
            // The number never wraps; the badge side takes whatever width is left.
            BigNumber(status.heartRate?.toString() ?: "--", "bpm", size = 60)
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f).padding(bottom = 8.dp), contentAlignment = Alignment.BottomEnd) { SignalPill(status) }
        }

        Box(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(232.dp)
                .clip(RoundedCornerShape(16.dp)).border(1.dp, t.paperLine, RoundedCornerShape(16.dp)),
        ) {
            LiveEcgChart(
                trace = vm.engine.trace,
                version = vm.engine.traceVersion,
                fs = FmDemodulator.OUTPUT_RATE,
                secondsAcross = 4f,
                modifier = Modifier.fillMaxSize().semantics { contentDescription = "Live ECG waveform" },
            )
            val noContact = status.listening && status.stats.quality == SignalQuality.NONE &&
                (status.recState == RecState.IDLE || status.recState == RecState.ARMED)
            if (noContact) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "Rest two fingers of each hand\non the KardiaMobile electrodes",
                        Modifier.clip(RoundedCornerShape(12.dp)).background(t.overlay).padding(horizontal = 16.dp, vertical = 12.dp),
                        fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center,
                    )
                }
            }
        }

        Text("Lead I · 25 mm/s · 10 mm/mV", Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 6.dp),
            fontFamily = MonoFamily, fontSize = 11.sp, color = t.ink2, textAlign = TextAlign.End, maxLines = 1)

        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            if (!micGranted) {
                OCard(Modifier.fillMaxWidth()) {
                    Text("Microphone access is needed", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text("KardiaMobile sends the ECG to the phone as a near-ultrasonic tone, so OpenEKG listens with the microphone. Audio never leaves the device.",
                        fontSize = 14.sp, color = t.ink2)
                    PrimaryPillButton("Allow microphone", onRequestMic, Modifier.fillMaxWidth(), height = 48.dp)
                }
            } else {
                RecordControls(vm, status, settings.durationSec, settings.autoStart, onHelp = { help = true })
            }
            status.error?.let { Text(it, color = t.danger, fontSize = 14.sp, textAlign = TextAlign.Center) }
        }
    }

    if (help) HowToDialog(vm, status, onDismiss = { help = false })
}

private fun signalLabel(status: LiveStatus): String = when {
    !status.listening -> "Microphone off"
    status.stats.quality == SignalQuality.GOOD -> "Good signal"
    status.stats.quality == SignalQuality.FAIR -> "Weak signal"
    else -> "No signal"
}

@Composable
private fun SignalPill(status: LiveStatus) {
    val t = LocalOekg.current
    val (lit, bg, fg, barColor) = when {
        !status.listening -> Quad(0, t.neutralBg, t.ink2, t.ink2)
        status.stats.quality == SignalQuality.GOOD -> Quad(3, t.goodBg, t.goodFg, t.good)
        status.stats.quality == SignalQuality.FAIR -> Quad(2, t.warnBg, t.warnFg, t.warn)
        else -> Quad(0, t.neutralBg, t.ink3, t.ink2)
    }
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(bg).padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.height(14.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf(6, 10, 14).forEachIndexed { i, h ->
                Box(Modifier.size(4.dp, h.dp).clip(RoundedCornerShape(1.dp)).background(if (i < lit) barColor else t.barOff))
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(signalLabel(status), color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

private data class Quad(val lit: Int, val bg: Color, val fg: Color, val bar: Color)

@Composable
private fun RecordControls(vm: EcgViewModel, status: LiveStatus, durationSec: Int, autoStart: Boolean, onHelp: () -> Unit) {
    val t = LocalOekg.current
    when (status.recState) {
        RecState.IDLE, RecState.ARMED -> if (status.autoStartIn != null) {
            AutoCountdown(status, onCancel = { vm.engine.cancel() },
                onStartNow = if (status.recState == RecState.ARMED) ({ vm.engine.startNow() }) else null)
        } else if (status.recState == RecState.ARMED) {
            ArmedWaiting(vm)
        } else {
            val enabled = status.listening
            Box(
                Modifier.size(96.dp).clip(CircleShape).background(if (enabled) t.recordRing else t.line)
                    .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Record ${formatDuration(durationSec)}") { vm.record() }
                    .padding(4.dp).clip(CircleShape).background(if (enabled) t.record else t.line2),
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(30.dp).clip(CircleShape).background(t.onRecord)) }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Record ${formatDuration(durationSec)}", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    when {
                        !autoStart -> "Starts as soon as you tap"
                        status.awaitingLift && status.stats.quality != SignalQuality.NONE ->
                            "Lift your fingers, then rest them again to record another"
                        else -> "Starts on its own after 3 s of steady signal"
                    },
                    fontSize = 14.sp, color = t.ink2, textAlign = TextAlign.Center,
                )
            }
            Row(
                Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onHelp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(OIcons.Info, null, Modifier.size(18.dp), tint = t.primary)
                Spacer(Modifier.width(6.dp))
                Text("How to get a clean reading", color = t.primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            vm.lastSaved?.let { id ->
                OCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(OIcons.Check, null, Modifier.size(18.dp), tint = t.good)
                        Spacer(Modifier.width(8.dp))
                        Text("Recording saved", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        TextButton(onClick = { vm.navigate(Screen.Detail(id)) }) { Text("View", fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }
        RecState.RECORDING, RecState.PAUSED, RecState.SAVING -> {
            val paused = status.recState == RecState.PAUSED
            val saving = status.recState == RecState.SAVING
            val frac = if (saving) 1f else (status.recordedSec / status.targetSec).coerceIn(0f, 1f)
            ProgressRing(frac, if (paused) t.warn else t.record, clock(status.recordedSec.toInt()), "of ${clock(status.targetSec)}")
            when {
                saving -> Text("Saving…", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                paused -> Text(
                    "Paused — contact lost. Rest two fingers of each hand on the electrodes; recording picks up on its own.",
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.warnBg).padding(horizontal = 14.dp, vertical = 10.dp),
                    color = t.warnFg, fontSize = 14.sp, lineHeight = 20.sp,
                )
                else -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(t.record))
                    Spacer(Modifier.width(8.dp))
                    Text("Recording — hold still", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinePillButton("Discard", { vm.engine.cancel() }, Modifier.weight(1f), color = t.danger, enabled = !saving)
                PrimaryPillButton("Finish & save", { vm.engine.finish() }, Modifier.weight(1f), enabled = !saving)
            }
        }
    }
}

@Composable
private fun ArmedWaiting(vm: EcgViewModel) {
    val t = LocalOekg.current
    Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 3.dp.toPx()
            drawCircle(t.waitRing, radius = size.minDimension / 2 - w / 2,
                style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 2.2f, w * 2.2f))))
        }
        Text("ready", fontFamily = MonoFamily, fontSize = 15.sp, color = t.ink2)
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Waiting for a steady signal", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text("Relax your arms and keep your fingers still", fontSize = 14.sp, color = t.ink2, textAlign = TextAlign.Center)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinePillButton("Cancel", { vm.engine.cancel() }, Modifier.weight(1f))
        PrimaryPillButton("Start now", { vm.engine.startNow() }, Modifier.weight(1f))
    }
}

/** Auto-start countdown: a ring filling over 3 s of steady signal, with a way out. */
@Composable
private fun AutoCountdown(status: LiveStatus, onCancel: () -> Unit, onStartNow: (() -> Unit)?) {
    val t = LocalOekg.current
    val left = status.autoStartIn ?: 0f
    val total = EcgEngine.STEADY_TICKS * EcgEngine.QUALITY_WINDOW_SEC.toFloat()
    val weak = status.stats.quality == SignalQuality.FAIR
    val secs = kotlin.math.ceil(left).toInt().coerceAtLeast(1)
    ProgressRing(1f - left / total, if (weak) t.warn else t.primary, "$secs", null, bigSize = 44,
        modifier = Modifier.semantics { contentDescription = "Recording starts in $secs seconds" })
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (weak) "Signal weak — hold still" else "Recording starts in $secs s", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text("Keep your fingers still", fontSize = 14.sp, color = t.ink2, textAlign = TextAlign.Center)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinePillButton("Cancel", onCancel, Modifier.weight(1f))
        if (onStartNow != null) PrimaryPillButton("Start now", onStartNow, Modifier.weight(1f))
    }
}

@Composable
private fun ProgressRing(frac: Float, color: Color, big: String, small: String?, modifier: Modifier = Modifier, bigSize: Int = 30) {
    val t = LocalOekg.current
    Box(modifier.size(120.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 8.dp.toPx()
            val inset = w / 2 + 4.dp.toPx()
            val arcSize = Size(size.width - 2 * inset, size.height - 2 * inset)
            drawCircle(t.line, radius = arcSize.width / 2, style = Stroke(w))
            drawArc(color, -90f, 360f * frac, false, Offset(inset, inset), arcSize, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(big, fontFamily = MonoFamily, fontSize = bigSize.sp, lineHeight = bigSize.sp, fontWeight = FontWeight.Medium, letterSpacing = (-1).sp)
            if (small != null) Text(small, fontFamily = MonoFamily, fontSize = 13.sp, color = t.ink2)
        }
    }
}

@Composable
private fun HowToDialog(vm: EcgViewModel, status: LiveStatus, onDismiss: () -> Unit) {
    val t = LocalOekg.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("How to get a clean reading") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("1. Keep the KardiaMobile within about 30 cm of the phone, near its bottom microphone.")
                Text("2. Rest two fingers of each hand on the electrodes (left hand on one, right hand on the other). Relax your arms.")
                Text("3. Wait for a good signal. With auto-start on, recording begins by itself.")
                if (status.listening) {
                    Text(
                        String.format(Locale.US, "Carrier %.0f dBFS · jitter %.0f Hz · offset %+.0f Hz",
                            status.stats.carrierDbfs, status.stats.noiseHz, status.stats.meanOffsetHz),
                        fontFamily = MonoFamily, fontSize = 12.sp, color = t.ink2,
                    )
                    TextButton(onClick = { vm.autoDetectCarrier() }) { Text("Signal never steadies? Auto-tune carrier") }
                    vm.carrierMessage?.let { Text(it, fontSize = 13.sp, color = t.ink2) }
                }
                Text("Not a medical device. For personal record-keeping only.", fontSize = 12.sp, color = t.ink2)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

private fun clock(sec: Int) = "%d:%02d".format(sec / 60, sec % 60)

fun formatDuration(sec: Int): String = when {
    sec % 60 == 0 && sec >= 60 -> "${sec / 60} min"
    else -> "$sec s"
}
