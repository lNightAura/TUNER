package com.nightaura.nighttuner

import android.content.Context
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min

/* ───────────────────────────── Data ───────────────────────────── */

/** One chord quality. tones = (semitones above the root, scale degree) used to spell the notes. */
internal class ChordType(
    val id: String,
    val chip: String,
    val title: String,
    val suffix: String,
    val tones: List<Pair<Int, Int>>
)

internal val chordTypes = listOf(
    ChordType("maj", "Major", "Major", "", listOf(0 to 1, 4 to 3, 7 to 5)),
    ChordType("min", "Minor", "Minor", "m", listOf(0 to 1, 3 to 3, 7 to 5)),
    ChordType("7", "7", "Dominant 7th", "7", listOf(0 to 1, 4 to 3, 7 to 5, 10 to 7)),
    ChordType("maj7", "maj7", "Major 7th", "maj7", listOf(0 to 1, 4 to 3, 7 to 5, 11 to 7)),
    ChordType("m7", "m7", "Minor 7th", "m7", listOf(0 to 1, 3 to 3, 7 to 5, 10 to 7)),
    ChordType("sus2", "sus2", "Suspended 2nd", "sus2", listOf(0 to 1, 2 to 2, 7 to 5)),
    ChordType("sus4", "sus4", "Suspended 4th", "sus4", listOf(0 to 1, 5 to 4, 7 to 5)),
    ChordType("5", "5", "Power Chord", "5", listOf(0 to 1, 7 to 5)),
    ChordType("dim", "dim", "Diminished", "dim", listOf(0 to 1, 3 to 3, 6 to 5)),
    ChordType("aug", "aug", "Augmented", "aug", listOf(0 to 1, 4 to 3, 8 to 5)),
    ChordType("6", "6", "Major 6th", "6", listOf(0 to 1, 4 to 3, 7 to 5, 9 to 6)),
    ChordType("m6", "m6", "Minor 6th", "m6", listOf(0 to 1, 3 to 3, 7 to 5, 9 to 6)),
    ChordType("add9", "add9", "Add 9", "add9", listOf(0 to 1, 4 to 3, 7 to 5, 2 to 9)),
    ChordType("9", "9", "Dominant 9th", "9", listOf(0 to 1, 4 to 3, 7 to 5, 10 to 7, 2 to 9)),
    ChordType("maj9", "maj9", "Major 9th", "maj9", listOf(0 to 1, 4 to 3, 7 to 5, 11 to 7, 2 to 9)),
    ChordType("m9", "m9", "Minor 9th", "m9", listOf(0 to 1, 3 to 3, 7 to 5, 10 to 7, 2 to 9)),
    ChordType("dim7", "dim7", "Diminished 7th", "dim7", listOf(0 to 1, 3 to 3, 6 to 5, 9 to 7)),
    ChordType("m7b5", "m7♭5", "Half-Diminished (m7♭5)", "m7♭5", listOf(0 to 1, 3 to 3, 6 to 5, 10 to 7)),
    ChordType("7sus4", "7sus4", "Dominant 7th Suspended 4th", "7sus4", listOf(0 to 1, 5 to 4, 7 to 5, 10 to 7)),
    ChordType("mmaj7", "m(maj7)", "Minor-Major 7th", "m(maj7)", listOf(0 to 1, 3 to 3, 7 to 5, 11 to 7)),
    ChordType("69", "6/9", "Six-Nine", "6/9", listOf(0 to 1, 4 to 3, 7 to 5, 9 to 6, 2 to 9)),
    ChordType("7b5", "7♭5", "Dominant 7th ♭5", "7♭5", listOf(0 to 1, 4 to 3, 6 to 5, 10 to 7)),
    ChordType("7s5", "7♯5", "Dominant 7th ♯5", "7♯5", listOf(0 to 1, 4 to 3, 8 to 5, 10 to 7)),
    ChordType("7b9", "7♭9", "Dominant 7th ♭9", "7♭9", listOf(0 to 1, 4 to 3, 7 to 5, 10 to 7, 1 to 9)),
    ChordType("7s9", "7♯9", "Dominant 7th ♯9", "7♯9", listOf(0 to 1, 4 to 3, 7 to 5, 10 to 7, 3 to 9))
)

private val rootLabels = arrayOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")
private val rootAlt = arrayOf(null, "D♭", null, "D♯", null, null, "G♭", null, "G♯", null, "A♯", null)
private val rootLetterIndex = intArrayOf(0, 0, 1, 2, 2, 3, 3, 4, 5, 5, 6, 6)
private val letterNames = arrayOf("C", "D", "E", "F", "G", "A", "B")
private val letterPitch = intArrayOf(0, 2, 4, 5, 7, 9, 11)
private val majorScale = intArrayOf(0, 2, 4, 5, 7, 9, 11)

private fun spellNote(root: Int, semis: Int, degree: Int): String {
    val li = (rootLetterIndex[root] + degree - 1) % 7
    val target = (root + semis) % 12
    var diff = (target - letterPitch[li] + 12) % 12
    if (diff > 6) diff -= 12
    val accidental = when {
        diff == 0 -> ""
        diff > 0 -> "♯".repeat(diff)
        else -> "♭".repeat(-diff)
    }
    return letterNames[li] + accidental
}

private fun degreeLabel(semis: Int, degree: Int): String {
    val base = majorScale[(degree - 1) % 7]
    val diff = semis - base
    val accidental = when {
        diff == 0 -> ""
        diff > 0 -> "♯".repeat(diff)
        else -> "♭".repeat(-diff)
    }
    return accidental + degree
}

private fun chordName(root: Int, type: ChordType): String = rootLabels[root] + type.suffix

internal class Voicing(val frets: IntArray, val fingers: IntArray) {
    val baseFret: Int
    init {
        val fretted = frets.filter { it > 0 }
        val maxFret = fretted.maxOrNull() ?: 0
        val minFret = fretted.minOrNull() ?: 1
        baseFret = if (maxFret <= 5) 1 else minFret
    }
}

internal object ChordBook {
    private var cache: Map<String, List<Voicing>>? = null

    fun load(context: Context): Map<String, List<Voicing>> {
        cache?.let { return it }
        val map = HashMap<String, MutableList<Voicing>>()
        try {
            context.assets.open("chords.txt").bufferedReader().useLines { lines ->
                for (line in lines) {
                    val parts = line.trim().split("|")
                    if (parts.size != 4) continue
                    val frets = parts[2].split(",").map { if (it == "x") -1 else it.toInt() }
                    val fingers = parts[3].split(",").map { it.toInt() }
                    if (frets.size != 6 || fingers.size != 6) continue
                    map.getOrPut(parts[0] + "|" + parts[1]) { mutableListOf() }
                        .add(Voicing(frets.toIntArray(), fingers.toIntArray()))
                }
            }
        } catch (e: Exception) {
        }
        cache = map
        return map
    }
}

/* ───────────────────────────── Diagram ───────────────────────────── */

@Composable
internal fun ChordDiagram(p: Palette, v: Voicing, modifier: Modifier = Modifier, compact: Boolean = false) {
    val paint = remember {
        android.graphics.Paint().apply {
            isAntiAlias = true
            typeface = Typeface.SERIF
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val u = if (compact) 0.75f else 1.2f
        val gridLeft = w * 0.17f
        val gridRight = w * 0.93f
        val gridTop = h * 0.17f
        val gridBottom = h * 0.97f
        val sg = (gridRight - gridLeft) / 5f
        val fg = (gridBottom - gridTop) / 5f
        val dot = min(sg, fg) * 0.40f

        // strings (thicker towards the bass)
        for (i in 0..5) {
            val x = gridLeft + sg * i
            drawLine(
                color = p.muted.copy(alpha = 0.85f),
                start = Offset(x, gridTop),
                end = Offset(x, gridBottom),
                strokeWidth = (0.9f + 0.28f * (5 - i)) * u.dp.toPx()
            )
        }
        // frets and nut
        for (j in 0..5) {
            val y = gridTop + fg * j
            val isNut = j == 0 && v.baseFret == 1
            drawLine(
                color = if (isNut) p.accent else p.muted.copy(alpha = 0.6f),
                start = Offset(gridLeft - (if (isNut) 1f else 0f), y),
                end = Offset(gridRight + (if (isNut) 1f else 0f), y),
                strokeWidth = (if (isNut) 4.5f else 1f) * u.dp.toPx()
            )
        }
        // position label (e.g. 5fr)
        if (v.baseFret > 1) {
            drawIntoCanvas { c ->
                paint.color = p.accent.toArgb()
                paint.textSize = (if (compact) 9.sp else 14.sp).toPx()
                paint.textAlign = android.graphics.Paint.Align.RIGHT
                c.nativeCanvas.drawText(
                    v.baseFret.toString() + "fr",
                    gridLeft - 5.dp.toPx(),
                    gridTop + fg * 0.5f + paint.textSize * 0.35f,
                    paint
                )
                paint.textAlign = android.graphics.Paint.Align.CENTER
            }
        }
        // muted (x) and open (o) markers
        val markY = gridTop * 0.5f
        val mr = min(sg * 0.20f, gridTop * 0.26f)
        for (i in 0..5) {
            val x = gridLeft + sg * i
            val f = v.frets[i]
            if (f < 0) {
                val sw = 1.6f * u.dp.toPx()
                drawLine(color = p.muted, start = Offset(x - mr, markY - mr), end = Offset(x + mr, markY + mr), strokeWidth = sw)
                drawLine(color = p.muted, start = Offset(x - mr, markY + mr), end = Offset(x + mr, markY - mr), strokeWidth = sw)
            } else if (f == 0) {
                drawCircle(color = p.accent, radius = mr, center = Offset(x, markY), style = Stroke(width = 1.6f * u.dp.toPx()))
            }
        }
        // barres
        val barred = BooleanArray(6)
        for (finger in 1..4) {
            val idx = (0..5).filter { v.fingers[it] == finger && v.frets[it] > 0 }
            if (idx.size >= 2 && idx.map { v.frets[it] }.distinct().size == 1) {
                val row = v.frets[idx[0]] - v.baseFret
                val cy = gridTop + fg * (row + 0.5f)
                val x1 = gridLeft + sg * idx.min()
                val x2 = gridLeft + sg * idx.max()
                drawRoundRect(
                    brush = p.goldBrush,
                    topLeft = Offset(x1 - dot, cy - dot),
                    size = Size(x2 - x1 + 2f * dot, 2f * dot),
                    cornerRadius = CornerRadius(dot, dot)
                )
                for (i in idx) barred[i] = true
                if (!compact) {
                    drawIntoCanvas { c ->
                        paint.color = p.onGold.toArgb()
                        paint.textSize = dot * 1.15f
                        c.nativeCanvas.drawText(finger.toString(), x1, cy + paint.textSize * 0.35f, paint)
                    }
                }
            }
        }
        // finger dots
        for (i in 0..5) {
            val f = v.frets[i]
            if (f <= 0 || barred[i]) continue
            val row = f - v.baseFret
            val cx = gridLeft + sg * i
            val cy = gridTop + fg * (row + 0.5f)
            drawCircle(brush = p.goldBrush, radius = dot, center = Offset(cx, cy))
            if (!compact && v.fingers[i] > 0) {
                drawIntoCanvas { c ->
                    paint.color = p.onGold.toArgb()
                    paint.textSize = dot * 1.15f
                    c.nativeCanvas.drawText(v.fingers[i].toString(), cx, cy + paint.textSize * 0.35f, paint)
                }
            }
        }
    }
}

/* ───────────────────────────── Screen ───────────────────────────── */

@Composable
internal fun ChordsScreen(p: Palette) {
    val context = LocalContext.current
    val book = remember { ChordBook.load(context) }
    var typeIndex by remember { mutableIntStateOf(0) }
    var root by remember { mutableStateOf<Int?>(null) }
    var voicingIndex by remember { mutableIntStateOf(0) }
    BackHandler(enabled = root != null) { root = null }

    val type = chordTypes[typeIndex]
    val selected = root

    Panel(p, "CHORD LIBRARY") {
        if (selected == null) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                chordTypes.forEachIndexed { i, t ->
                    ChoiceChip(p, t.chip, i == typeIndex) { typeIndex = i }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(type.title, color = p.accent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(
                type.tones.joinToString("  ·  ") { degreeLabel(it.first, it.second) },
                color = p.muted, fontSize = 12.sp, letterSpacing = 1.sp
            )
            Spacer(Modifier.height(14.dp))
            (0..11).chunked(3).forEach { rowRoots ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rowRoots.forEach { r ->
                        ChordCard(
                            p, chordName(r, type), book[r.toString() + "|" + type.id]?.firstOrNull(),
                            Modifier.weight(1f)
                        ) {
                            voicingIndex = 0
                            root = r
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        } else {
            val voicings = book[selected.toString() + "|" + type.id].orEmpty()
            if (voicings.isEmpty()) {
                Text("No voicings available.", color = p.muted, fontSize = 14.sp)
            } else {
                val index = voicingIndex.coerceIn(0, voicings.lastIndex)
                val v = voicings[index]
                ChordDetail(
                    p = p,
                    rootIndex = selected,
                    type = type,
                    voicing = v,
                    index = index,
                    count = voicings.size,
                    onBack = { root = null },
                    onPrev = { voicingIndex = (index - 1 + voicings.size) % voicings.size },
                    onNext = { voicingIndex = (index + 1) % voicings.size }
                )
            }
        }
    }
}

@Composable
private fun ChordCard(p: Palette, name: String, voicing: Voicing?, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.clip(shape).border(1.dp, p.hairline, shape).clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (voicing != null) {
            ChordDiagram(p, voicing, Modifier.fillMaxWidth().aspectRatio(0.82f), compact = true)
        }
        Spacer(Modifier.height(4.dp))
        Text(name, color = p.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

private val stringNames = arrayOf("E", "A", "D", "G", "B", "e")
private val fingerNames = arrayOf("", "Index", "Middle", "Ring", "Pinky")

@Composable
private fun ChordDetail(
    p: Palette,
    rootIndex: Int,
    type: ChordType,
    voicing: Voicing,
    index: Int,
    count: Int,
    onBack: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "‹  BACK", color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onBack).padding(end = 12.dp, top = 6.dp, bottom = 6.dp)
        )
        Spacer(Modifier.weight(1f))
        Text("VOICING ${index + 1} / $count", color = p.muted, fontSize = 11.sp, letterSpacing = 1.5.sp)
    }
    Spacer(Modifier.height(6.dp))
    Text(
        chordName(rootIndex, type), color = p.ink, fontSize = 52.sp, fontWeight = FontWeight.Light,
        modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
    )
    val alt = rootAlt[rootIndex]
    Text(
        rootLabels[rootIndex] + " " + type.title + (if (alt != null) "   ·   also written " + alt + type.suffix else ""),
        color = p.muted, fontSize = 12.sp, fontStyle = FontStyle.Italic,
        modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(6.dp))
    Text(
        type.tones.joinToString("  ·  ") { spellNote(rootIndex, it.first, it.second) },
        color = p.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp,
        modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(14.dp))
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        ChordDiagram(p, voicing, Modifier.width(230.dp).height(270.dp))
    }
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton(p, "‹  PREVIOUS", Modifier.weight(1f), onClick = onPrev)
        PillButton(p, "NEXT  ›", Modifier.weight(1f), filled = true, onClick = onNext)
    }
    Spacer(Modifier.height(18.dp))
    Text("HOW TO PLAY", color = p.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
    Spacer(Modifier.height(8.dp))

    for (finger in 1..4) {
        val idx = (0..5).filter { voicing.fingers[it] == finger && voicing.frets[it] > 0 }
        if (idx.isEmpty()) continue
        val fret = voicing.frets[idx[0]]
        val detail = if (idx.size >= 2) {
            "Barre · fret " + fret + " · strings " + (6 - idx.min()) + "–" + (6 - idx.max())
        } else {
            "Fret " + fret + " · string " + (6 - idx[0]) + " (" + stringNames[idx[0]] + ")"
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(p.goldBrush),
                contentAlignment = Alignment.Center
            ) {
                Text(finger.toString(), color = p.onGold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(fingerNames[finger] + " finger", color = p.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(detail, color = p.muted, fontSize = 12.sp)
            }
        }
    }
    val open = (0..5).filter { voicing.frets[it] == 0 }
    val muted = (0..5).filter { voicing.frets[it] < 0 }
    if (open.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        Text(
            "Open strings: " + open.joinToString(", ") { stringNames[it] + " (" + (6 - it) + ")" },
            color = p.ink, fontSize = 13.sp
        )
    }
    if (muted.isNotEmpty()) {
        Spacer(Modifier.height(4.dp))
        Text(
            "Don't play: " + muted.joinToString(", ") { stringNames[it] + " (" + (6 - it) + ")" },
            color = p.muted, fontSize = 13.sp
        )
    }
    Spacer(Modifier.height(8.dp))
    Text(
        "Strings are numbered 6 (thickest, low E) to 1 (thinnest, high e).",
        color = p.muted, fontSize = 11.sp, fontStyle = FontStyle.Italic
    )
}
