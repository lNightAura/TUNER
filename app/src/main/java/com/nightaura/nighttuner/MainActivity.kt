package com.nightaura.nighttuner

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.SoundPool
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/* ───────────────────────────── Activity ───────────────────────────── */

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { NightTunerApp() }
    }
}

/* ───────────────────────────── Shared state ───────────────────────────── */

private class MetronomeState {
    var bpm by mutableIntStateOf(90)
    var beatsPerBar by mutableIntStateOf(4)
    var running by mutableStateOf(false)
    var beat by mutableIntStateOf(0)
}

private class PracticeState {
    var seconds by mutableIntStateOf(0)
    var active by mutableStateOf(false)
}

private data class Pitch(val note: String, val hz: Double, val cents: Int)

/** Real wooden-metronome "tick" and "tock" samples (res/raw), played with a low-latency SoundPool. */
private class ClickSounds(context: Context) {
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
    private val tick = pool.load(context, R.raw.metro_tick, 1)
    private val tock = pool.load(context, R.raw.metro_tock, 1)

    fun play(accent: Boolean) {
        pool.play(if (accent) tock else tick, 1f, 1f, 1, 0, 1f)
    }

    fun release() {
        pool.release()
    }
}

/* ───────────────────────────── App shell ───────────────────────────── */

@Composable
private fun NightTunerApp() {
    val context = LocalContext.current
    val view = LocalView.current
    val prefs = remember { context.getSharedPreferences("night_tuner", Context.MODE_PRIVATE) }
    var themeIndex by remember { mutableIntStateOf(prefs.getInt("theme", 0).coerceIn(0, palettes.lastIndex)) }
    var page by remember { mutableIntStateOf(0) }
    val metronome = remember { MetronomeState() }
    val practice = remember { PracticeState() }
    val clicks = remember { ClickSounds(context.applicationContext) }
    val recorder = remember { RecorderEngine(context.applicationContext) }
    val recordStore = remember { RecordStore(context.applicationContext) }
    val musicStore = remember { MusicStore(context.applicationContext) }
    val player = remember { AudioPlayer() }
    val p = palettes[themeIndex]

    DisposableEffect(Unit) {
        val lifecycle = (context as? ComponentActivity)?.lifecycle
        val observer = object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                if (event == Lifecycle.Event.ON_STOP) recorder.pause()
            }
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            recorder.abort()
            player.stop()
            clicks.release()
        }
    }

    // Metronome, practice timer, recorder and player keep running while you switch tabs.
    MetronomeEngine(metronome, clicks)
    LaunchedEffect(practice.active) {
        while (practice.active) {
            delay(1000)
            practice.seconds++
        }
    }
    LaunchedEffect(recorder.state) {
        view.keepScreenOn = recorder.state == RecState.RECORDING
        while (recorder.state != RecState.IDLE) {
            recorder.tick()
            delay(70)
        }
    }
    LaunchedEffect(player.isPlaying) {
        while (player.isPlaying) {
            player.tick()
            delay(250)
        }
    }

    SideEffect {
        val window = (view.context as? Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = p.light
            controller.isAppearanceLightNavigationBars = p.light
        }
    }

    val scheme = if (p.light) {
        lightColorScheme(primary = p.accent, background = p.bgBottom, surface = p.panel, onSurface = p.ink)
    } else {
        darkColorScheme(primary = p.accent, background = p.bgBottom, surface = p.panel, onSurface = p.ink)
    }

    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalTextStyle provides TextStyle(fontFamily = FontFamily.Serif, color = p.ink, fontSize = 14.sp)
        ) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(p.bgTop, p.bgBottom)))) {
                Column(
                    Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp)
                ) {
                    Header(p, themeIndex) { index ->
                        themeIndex = index
                        prefs.edit().putInt("theme", index).apply()
                    }
                    Spacer(Modifier.height(18.dp))
                    Box(Modifier.weight(1f)) {
                        Crossfade(targetState = page, animationSpec = tween(250), label = "page") { target ->
                            when (target) {
                                0 -> TunerScreen(p, recorder.state != RecState.IDLE)
                                1 -> MetronomeScreen(p, metronome)
                                2 -> ChordsScreen(p)
                                3 -> MusicScreen(p, musicStore)
                                4 -> RecordScreen(p, recorder, recordStore, player)
                                else -> PracticeScreen(p, practice)
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    BottomNav(p, page) { page = it }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun Header(p: Palette, themeIndex: Int, onTheme: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).border(1.5.dp, p.goldBrush, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text("✦", color = p.accent, fontSize = 18.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("NIGHT TUNER", color = p.accent, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
            Text("A quiet space for better practice", color = p.muted, fontSize = 11.sp, letterSpacing = 0.8.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            palettes.forEachIndexed { i, pal ->
                val selected = i == themeIndex
                Box(
                    Modifier.size(28.dp).clip(CircleShape)
                        .border(if (selected) 1.5.dp else 1.dp, if (selected) p.accent else p.muted.copy(alpha = 0.35f), CircleShape)
                        .clickable { onTheme(i) },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier.size(18.dp).clip(CircleShape).background(
                            Brush.linearGradient(
                                0f to pal.bgTop, 0.5f to pal.bgTop,
                                0.5f to pal.goldLight, 1f to pal.goldLight
                            )
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomNav(p: Palette, page: Int, onSelect: (Int) -> Unit) {
    val items: List<Pair<String, ImageVector>> = listOf(
        "TUNER" to Icons.Rounded.GraphicEq,
        "METRO" to Icons.Rounded.MusicNote,
        "CHORDS" to Icons.Rounded.LibraryMusic,
        "MUSIC" to Icons.Rounded.PhotoLibrary,
        "RECORD" to Icons.Rounded.Mic,
        "PRACTICE" to Icons.Rounded.Timer
    )
    val outer = RoundedCornerShape(24.dp)
    val inner = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().clip(outer).background(p.panel).border(1.dp, p.hairline, outer).padding(5.dp)
    ) {
        items.forEachIndexed { i, item ->
            val selected = page == i
            Column(
                Modifier.weight(1f).clip(inner)
                    .then(if (selected) Modifier.background(p.goldBrush) else Modifier)
                    .clickable { onSelect(i) }
                    .padding(vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(item.second, contentDescription = null, tint = if (selected) p.onGold else p.muted, modifier = Modifier.size(21.dp))
                Spacer(Modifier.height(3.dp))
                Text(
                    item.first, color = if (selected) p.onGold else p.muted,
                    fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp,
                    maxLines = 1, softWrap = false
                )
            }
        }
    }
}

/* ───────────────────────────── Tuner ───────────────────────────── */

@Composable
private fun TunerScreen(p: Palette, micBusy: Boolean) {
    val context = LocalContext.current
    val view = LocalView.current
    var pitch by remember { mutableStateOf<Pitch?>(null) }
    var listening by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            error = ""
            listening = true
        } else {
            error = "Microphone permission is needed to hear your guitar."
        }
    }

    DisposableEffect(listening) {
        val running = AtomicBoolean(listening)
        var recorder: AudioRecord? = null
        var worker: Thread? = null
        if (listening) {
            try {
                val rate = 44100
                val minBuffer = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val rec = AudioRecord(
                    MediaRecorder.AudioSource.MIC, rate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    max(minBuffer, 16384)
                )
                recorder = rec
                if (rec.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("Microphone unavailable")
                rec.startRecording()
                view.keepScreenOn = true
                worker = Thread {
                    val buffer = ShortArray(4096)
                    var smooth = -1.0
                    var misses = 0
                    while (running.get()) {
                        val n = rec.read(buffer, 0, buffer.size)
                        if (n < 0) break
                        if (n == 0) continue
                        val data = DoubleArray(n) { buffer[it].toDouble() }
                        val hz = detectPitch(data, rate)
                        if (hz in 65.0..1200.0) {
                            misses = 0
                            smooth = if (smooth > 0 && abs(ln(hz / smooth)) < 0.04) smooth * 0.55 + hz * 0.45 else hz
                            pitch = describePitch(smooth)
                        } else {
                            misses++
                            if (misses > 8) {
                                pitch = null
                                smooth = -1.0
                            }
                        }
                    }
                }.apply {
                    name = "NightTunerAudio"
                    isDaemon = true
                    start()
                }
            } catch (e: Exception) {
                error = e.message ?: "Microphone error"
                listening = false
            }
        }
        onDispose {
            running.set(false)
            view.keepScreenOn = false
            try { recorder?.stop() } catch (_: Exception) {}
            try { worker?.join(250) } catch (_: Exception) {}
            try { recorder?.release() } catch (_: Exception) {}
        }
    }

    val current = pitch
    val inTune = current != null && abs(current.cents) <= 4
    val target = (current?.cents ?: 0).coerceIn(-50, 50) / 50f
    val needle by animateFloatAsState(
        targetValue = target,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow),
        label = "needle"
    )

    Panel(p, "CHROMATIC TUNER") {
        Text(
            current?.note ?: "—",
            color = if (inTune) p.good else p.ink,
            fontSize = 74.sp, fontWeight = FontWeight.Light,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
        )
        Text(
            if (current != null) String.format(Locale.US, "%.2f Hz", current.hz) else "Play one string",
            color = p.muted, fontSize = 14.sp, letterSpacing = 1.sp,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Canvas(Modifier.fillMaxWidth().height(170.dp)) {
            val spanDeg = 62f
            val cx = size.width / 2f
            val cy = size.height - 10.dp.toPx()
            val radius = min(size.width * 0.44f, size.height - 24.dp.toPx())
            val arcTopLeft = Offset(cx - radius, cy - radius)
            val arcSize = Size(radius * 2f, radius * 2f)

            drawArc(
                color = p.muted.copy(alpha = 0.22f),
                startAngle = -90f - spanDeg, sweepAngle = spanDeg * 2f, useCenter = false,
                topLeft = arcTopLeft, size = arcSize,
                style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
            )
            val zone = 5f / 50f * spanDeg
            drawArc(
                color = p.good.copy(alpha = if (inTune) 1f else 0.55f),
                startAngle = -90f - zone, sweepAngle = zone * 2f, useCenter = false,
                topLeft = arcTopLeft, size = arcSize,
                style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
            )
            for (i in -5..5) {
                val a = Math.toRadians((i * spanDeg / 5f).toDouble()).toFloat()
                val major = i == 0
                val r1 = radius - (if (major) 26.dp.toPx() else 18.dp.toPx())
                val r2 = radius - 11.dp.toPx()
                drawLine(
                    color = if (major) p.accent else p.muted.copy(alpha = 0.6f),
                    start = Offset(cx + sin(a) * r1, cy - cos(a) * r1),
                    end = Offset(cx + sin(a) * r2, cy - cos(a) * r2),
                    strokeWidth = if (major) 2.5.dp.toPx() else 1.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
            val na = Math.toRadians((needle * spanDeg).toDouble()).toFloat()
            val len = radius - 12.dp.toPx()
            drawLine(
                color = if (inTune) p.good else p.accent,
                start = Offset(cx, cy),
                end = Offset(cx + sin(na) * len, cy - cos(na) * len),
                strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round
            )
            drawCircle(brush = p.goldBrush, radius = 9.dp.toPx(), center = Offset(cx, cy))
            drawCircle(color = p.panel, radius = 3.5.dp.toPx(), center = Offset(cx, cy))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("♭  FLAT", color = p.muted, fontSize = 10.sp, letterSpacing = 1.sp)
            Text("IN TUNE", color = p.good, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Text("SHARP  ♯", color = p.muted, fontSize = 10.sp, letterSpacing = 1.sp)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            if (current == null) "— cents" else "${if (current.cents > 0) "+" else ""}${current.cents} cents",
            color = if (inTune) p.good else p.ink,
            fontSize = 26.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
        )
        Text(
            when {
                current == null -> "Waiting for a clear note"
                inTune -> "Perfectly tuned"
                current.cents > 0 -> "A little sharp · loosen the string"
                else -> "A little flat · tighten the string"
            },
            color = p.muted, fontSize = 12.sp, fontStyle = FontStyle.Italic,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("E2", "A2", "D3", "G3", "B3", "E4").forEach { s ->
                val active = current?.note == s
                Box(
                    Modifier.size(42.dp).clip(CircleShape)
                        .then(if (active) Modifier.background(p.goldBrush) else Modifier.border(1.dp, p.hairline, CircleShape)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(s, color = if (active) p.onGold else p.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        GoldButton(p, if (listening) "STOP LISTENING" else "START TUNING", filled = !listening) {
            if (listening) {
                listening = false
            } else if (micBusy) {
                error = "Stop the recording first — the microphone is in use."
            } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                error = ""
                listening = true
            } else {
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
        if (error.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(error, color = RecordRed, fontSize = 11.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "STANDARD GUITAR TUNING",
            color = p.muted, fontSize = 10.sp, letterSpacing = 1.5.sp,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
        )
    }
}

private val noteNames = arrayOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")

private fun describePitch(hz: Double): Pitch {
    val midi = (69 + 12 * ln(hz / 440.0) / ln(2.0)).roundToInt()
    val exact = 440.0 * 2.0.pow((midi - 69) / 12.0)
    val cents = (1200 * ln(hz / exact) / ln(2.0)).roundToInt()
    val name = noteNames[Math.floorMod(midi, 12)] + (Math.floorDiv(midi, 12) - 1)
    return Pitch(name, hz, cents)
}

/**
 * YIN-style pitch detector: far more stable than raw autocorrelation
 * (no octave jumps on low guitar strings). Returns -1.0 when no clear pitch is found.
 */
private fun detectPitch(x: DoubleArray, sampleRate: Int): Double {
    val n = x.size
    if (n < 2048) return -1.0
    var mean = 0.0
    for (v in x) mean += v
    mean /= n
    var energy = 0.0
    for (v in x) {
        val d = v - mean
        energy += d * d
    }
    if (kotlin.math.sqrt(energy / n) < 50.0) return -1.0

    val half = n / 2
    val minTau = sampleRate / 1000
    val maxTau = min(sampleRate / 65, half - 1)
    val diff = DoubleArray(maxTau + 1)
    for (tau in 1..maxTau) {
        var sum = 0.0
        for (i in 0 until half) {
            val d = x[i] - x[i + tau]
            sum += d * d
        }
        diff[tau] = sum
    }
    val cmnd = DoubleArray(maxTau + 1)
    cmnd[0] = 1.0
    var running = 0.0
    for (tau in 1..maxTau) {
        running += diff[tau]
        cmnd[tau] = if (running == 0.0) 1.0 else diff[tau] * tau / running
    }
    var tau = minTau
    var estimate = -1
    while (tau <= maxTau) {
        if (cmnd[tau] < 0.15) {
            while (tau + 1 <= maxTau && cmnd[tau + 1] < cmnd[tau]) tau++
            estimate = tau
            break
        }
        tau++
    }
    if (estimate < 1) return -1.0
    val refined = if (estimate < maxTau) {
        val s0 = cmnd[estimate - 1]
        val s1 = cmnd[estimate]
        val s2 = cmnd[estimate + 1]
        val denom = 2.0 * (2.0 * s1 - s2 - s0)
        if (denom != 0.0) estimate + (s2 - s0) / denom else estimate.toDouble()
    } else {
        estimate.toDouble()
    }
    return sampleRate / refined
}

/* ───────────────────────────── Metronome ───────────────────────────── */

@Composable
private fun MetronomeEngine(m: MetronomeState, clicks: ClickSounds) {
    LaunchedEffect(m.running) {
        if (!m.running) {
            m.beat = 0
            return@LaunchedEffect
        }
        withContext(Dispatchers.Default) {
            var index = 0
            var next = System.nanoTime()
            while (isActive) {
                val bar = m.beatsPerBar
                val b = index % bar
                m.beat = b
                clicks.play(b == 0)
                index = b + 1
                next += 60_000_000_000L / m.bpm
                val wait = (next - System.nanoTime()) / 1_000_000L
                if (wait < -250L) next = System.nanoTime() else if (wait > 0L) delay(wait)
            }
        }
    }
}

private fun tempoName(bpm: Int): String = when {
    bpm < 66 -> "Largo"
    bpm < 76 -> "Adagio"
    bpm < 108 -> "Andante"
    bpm < 120 -> "Moderato"
    bpm < 156 -> "Allegro"
    bpm < 176 -> "Vivace"
    else -> "Presto"
}

@Composable
private fun MetronomeScreen(p: Palette, m: MetronomeState) {
    Panel(p, "METRONOME") {
        Text(
            tempoName(m.bpm), color = p.accent, fontSize = 15.sp, fontStyle = FontStyle.Italic,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            RoundStepButton(p, "−") { m.bpm = (m.bpm - 1).coerceAtLeast(30) }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${m.bpm}", color = p.ink, fontSize = 76.sp, fontWeight = FontWeight.Light)
                Text("BEATS PER MINUTE", color = p.muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
            }
            RoundStepButton(p, "+") { m.bpm = (m.bpm + 1).coerceAtMost(250) }
        }
        Spacer(Modifier.height(8.dp))
        Slider(
            value = m.bpm.toFloat(),
            onValueChange = { m.bpm = it.roundToInt() },
            valueRange = 30f..250f,
            colors = SliderDefaults.colors(
                thumbColor = p.accent,
                activeTrackColor = p.accent,
                inactiveTrackColor = p.muted.copy(alpha = 0.25f)
            )
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("30", color = p.muted, fontSize = 11.sp)
            Text("250", color = p.muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(20.dp))
        Text("TIME SIGNATURE", color = p.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(10.dp))
        val chip = RoundedCornerShape(14.dp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(2, 3, 4, 6).forEach { n ->
                val selected = m.beatsPerBar == n
                Box(
                    Modifier.weight(1f).clip(chip)
                        .then(if (selected) Modifier.background(p.goldBrush) else Modifier.border(1.dp, p.hairline, chip))
                        .clickable {
                            m.beatsPerBar = n
                            m.beat = 0
                        }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("$n/4", color = if (selected) p.onGold else p.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            repeat(m.beatsPerBar) { i ->
                val active = m.running && i == m.beat
                val dot by animateDpAsState(if (active) 22.dp else 14.dp, tween(90), label = "dot")
                val color = when {
                    active && i == 0 -> p.accent
                    active -> p.ink.copy(alpha = 0.9f)
                    i == 0 -> p.accent.copy(alpha = 0.45f)
                    else -> p.muted.copy(alpha = 0.30f)
                }
                Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(dot).clip(CircleShape).background(color))
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        GoldButton(p, if (m.running) "STOP" else "START METRONOME", filled = !m.running) { m.running = !m.running }
    }
}

/* ───────────────────────────── Practice ───────────────────────────── */

@Composable
private fun PracticeScreen(p: Palette, s: PracticeState) {
    val h = s.seconds / 3600
    val min = (s.seconds / 60) % 60
    val sec = s.seconds % 60
    val progress = (s.seconds % 60) / 60f
    Panel(p, "PRACTICE SESSION") {
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 6.dp.toPx()
                    val d = size.minDimension - stroke
                    val topLeft = Offset(stroke / 2f, stroke / 2f)
                    drawArc(
                        color = p.muted.copy(alpha = 0.22f),
                        startAngle = -90f, sweepAngle = 360f, useCenter = false,
                        topLeft = topLeft, size = Size(d, d),
                        style = Stroke(width = stroke)
                    )
                    if (progress > 0f) {
                        drawArc(
                            brush = p.goldBrush,
                            startAngle = -90f, sweepAngle = 360f * progress, useCenter = false,
                            topLeft = topLeft, size = Size(d, d),
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        String.format(Locale.US, "%02d:%02d:%02d", h, min, sec),
                        color = p.ink, fontSize = 38.sp, fontWeight = FontWeight.Light
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("WITH YOUR GUITAR", color = p.muted, fontSize = 10.sp, letterSpacing = 1.8.sp)
                }
            }
        }
        Spacer(Modifier.height(26.dp))
        GoldButton(p, if (s.active) "PAUSE SESSION" else "START PRACTICE", filled = !s.active) { s.active = !s.active }
        Spacer(Modifier.height(6.dp))
        Text(
            "RESET", color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                s.active = false
                s.seconds = 0
            }.padding(vertical = 14.dp),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "A little practice every day makes a difference.",
            color = p.muted, fontSize = 13.sp, fontStyle = FontStyle.Italic,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
        )
    }
}
