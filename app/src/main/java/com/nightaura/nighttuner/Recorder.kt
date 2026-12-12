package com.nightaura.nighttuner

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/* ───────────────────────────── Formats & quality ───────────────────────────── */

internal enum class RecFormat(val label: String, val ext: String, val mime: String) {
    AAC("M4A · AAC", "m4a", "audio/mp4"),
    WAV("WAV · Lossless", "wav", "audio/wav"),
    OPUS("OGG · Opus", "ogg", "audio/ogg"),
    AMR("3GP · AMR-WB", "3gp", "audio/3gpp")
}

internal enum class RecQuality(val label: String) {
    LOW("Low"), MEDIUM("Medium"), HIGH("High"), STUDIO("Studio")
}

internal enum class RecState { IDLE, RECORDING, PAUSED }

private class AudioParams(val sampleRate: Int, val bitRate: Int, val channels: Int)

private fun paramsFor(f: RecFormat, q: RecQuality): AudioParams = when (f) {
    RecFormat.AAC -> when (q) {
        RecQuality.LOW -> AudioParams(22050, 64000, 1)
        RecQuality.MEDIUM -> AudioParams(44100, 128000, 1)
        RecQuality.HIGH -> AudioParams(44100, 192000, 2)
        RecQuality.STUDIO -> AudioParams(48000, 320000, 2)
    }
    RecFormat.WAV -> when (q) {
        RecQuality.LOW -> AudioParams(16000, 0, 1)
        RecQuality.MEDIUM -> AudioParams(44100, 0, 1)
        RecQuality.HIGH -> AudioParams(44100, 0, 2)
        RecQuality.STUDIO -> AudioParams(48000, 0, 2)
    }
    RecFormat.OPUS -> when (q) {
        RecQuality.LOW -> AudioParams(24000, 32000, 1)
        RecQuality.MEDIUM -> AudioParams(48000, 96000, 1)
        RecQuality.HIGH -> AudioParams(48000, 160000, 2)
        RecQuality.STUDIO -> AudioParams(48000, 256000, 2)
    }
    RecFormat.AMR -> when (q) {
        RecQuality.LOW -> AudioParams(16000, 8850, 1)
        RecQuality.MEDIUM -> AudioParams(16000, 12650, 1)
        RecQuality.HIGH -> AudioParams(16000, 18250, 1)
        RecQuality.STUDIO -> AudioParams(16000, 23850, 1)
    }
}

internal fun qualityInfo(f: RecFormat, q: RecQuality): String {
    val ap = paramsFor(f, q)
    val khz = String.format(Locale.US, "%.1f kHz", ap.sampleRate / 1000.0)
    val ch = if (ap.channels == 2) "stereo" else "mono"
    return if (f == RecFormat.WAV) "$khz · 16-bit · $ch" else (ap.bitRate / 1000.0).let {
        String.format(Locale.US, "%.0f kbps", it) + " · $khz · $ch"
    }
}

internal class PendingRecording(val file: File, val format: RecFormat, val durationMs: Long)

/* ───────────────────────────── Recorder engine ───────────────────────────── */

internal class RecorderEngine(private val context: Context) {
    var state by mutableStateOf(RecState.IDLE)
        private set
    var level by mutableFloatStateOf(0f)
        private set
    var elapsedMs by mutableLongStateOf(0L)
        private set
    var error by mutableStateOf("")
    var pending by mutableStateOf<PendingRecording?>(null)
    var selFormat by mutableStateOf(RecFormat.AAC)
    var selQuality by mutableStateOf(RecQuality.HIGH)

    private var recorder: MediaRecorder? = null
    private var wavThread: Thread? = null
    private val wavRunning = AtomicBoolean(false)
    private val wavPaused = AtomicBoolean(false)
    @Volatile private var wavPeak = 0
    private var outFile: File? = null
    private var activeFormat = RecFormat.AAC
    private var accumulated = 0L
    private var segmentStart = 0L

    @Suppress("DEPRECATION")
    private fun newRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()

    fun start() {
        if (state != RecState.IDLE) return
        error = ""
        val format = selFormat
        val dir = File(context.filesDir, "records/audio").apply { mkdirs() }
        val file = File(dir, "rec_" + System.currentTimeMillis() + "." + format.ext)
        val ap = paramsFor(format, selQuality)
        try {
            if (format == RecFormat.WAV) startWav(file, ap) else startMediaRecorder(file, format, ap)
            outFile = file
            activeFormat = format
            accumulated = 0L
            segmentStart = SystemClock.elapsedRealtime()
            elapsedMs = 0L
            level = 0f
            state = RecState.RECORDING
        } catch (e: Exception) {
            error = "Could not start recording: " + (e.message ?: "unknown error")
            file.delete()
        }
    }

    private fun startMediaRecorder(file: File, format: RecFormat, ap: AudioParams) {
        var lastError: Exception? = null
        for (channels in listOf(ap.channels, 1).distinct()) {
            val r = newRecorder()
            try {
                r.setAudioSource(MediaRecorder.AudioSource.MIC)
                when (format) {
                    RecFormat.AAC -> {
                        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    }
                    RecFormat.OPUS -> {
                        r.setOutputFormat(MediaRecorder.OutputFormat.OGG)
                        r.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
                    }
                    RecFormat.AMR -> {
                        r.setOutputFormat(MediaRecorder.OutputFormat.THREE_GPP)
                        r.setAudioEncoder(MediaRecorder.AudioEncoder.AMR_WB)
                    }
                    RecFormat.WAV -> {
                    }
                }
                r.setAudioChannels(channels)
                r.setAudioSamplingRate(ap.sampleRate)
                r.setAudioEncodingBitRate(ap.bitRate)
                r.setOutputFile(file.absolutePath)
                r.prepare()
                r.start()
                recorder = r
                return
            } catch (e: Exception) {
                lastError = e
                try {
                    r.release()
                } catch (_: Exception) {
                }
            }
        }
        throw lastError ?: IllegalStateException("Recorder failed to start")
    }

    private fun startWav(file: File, ap: AudioParams) {
        var lastError: Exception? = null
        for (channels in listOf(ap.channels, 1).distinct()) {
            val channelConfig = if (channels == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
            val minBuffer = AudioRecord.getMinBufferSize(ap.sampleRate, channelConfig, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuffer <= 0) continue
            val rec = try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC, ap.sampleRate, channelConfig,
                    AudioFormat.ENCODING_PCM_16BIT, max(minBuffer * 2, 16384)
                )
            } catch (e: Exception) {
                lastError = e
                continue
            }
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release()
                continue
            }
            val out = RandomAccessFile(file, "rw")
            out.setLength(0)
            out.write(ByteArray(44))
            rec.startRecording()
            wavRunning.set(true)
            wavPaused.set(false)
            val worker = Thread {
                val buf = ByteArray(8192)
                var total = 0L
                try {
                    while (wavRunning.get()) {
                        val n = rec.read(buf, 0, buf.size)
                        if (n < 0) break
                        if (n == 0) continue
                        if (wavPaused.get()) {
                            wavPeak = 0
                            continue
                        }
                        out.write(buf, 0, n)
                        total += n
                        var peak = 0
                        var i = 0
                        while (i + 1 < n) {
                            val s = (buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF)
                            val a = abs(s)
                            if (a > peak) peak = a
                            i += 2
                        }
                        wavPeak = peak
                    }
                } catch (_: Exception) {
                } finally {
                    try {
                        writeWavHeader(out, total, ap.sampleRate, channels)
                    } catch (_: Exception) {
                    }
                    try {
                        out.close()
                    } catch (_: Exception) {
                    }
                    try {
                        rec.stop()
                    } catch (_: Exception) {
                    }
                    try {
                        rec.release()
                    } catch (_: Exception) {
                    }
                }
            }
            worker.name = "NightTunerWav"
            worker.start()
            wavThread = worker
            return
        }
        throw lastError ?: IllegalStateException("Microphone unavailable")
    }

    private fun writeWavHeader(out: RandomAccessFile, dataLen: Long, sampleRate: Int, channels: Int) {
        val byteRate = sampleRate * channels * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray())
        header.putInt((36 + dataLen).toInt())
        header.put("WAVE".toByteArray())
        header.put("fmt ".toByteArray())
        header.putInt(16)
        header.putShort(1.toShort())
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort((channels * 2).toShort())
        header.putShort(16.toShort())
        header.put("data".toByteArray())
        header.putInt(dataLen.toInt())
        out.seek(0)
        out.write(header.array())
    }

    private fun currentElapsed(): Long =
        accumulated + (if (state == RecState.RECORDING) SystemClock.elapsedRealtime() - segmentStart else 0L)

    fun tick() {
        elapsedMs = currentElapsed()
        if (state != RecState.RECORDING) {
            level = 0f
            return
        }
        val raw = try {
            if (activeFormat == RecFormat.WAV) wavPeak else (recorder?.maxAmplitude ?: 0)
        } catch (e: Exception) {
            0
        }
        val target = sqrt((raw / 32767f).coerceIn(0f, 1f))
        level = max(target, level * 0.8f)
    }

    fun pause() {
        if (state != RecState.RECORDING) return
        try {
            if (activeFormat == RecFormat.WAV) wavPaused.set(true) else recorder?.pause()
        } catch (e: Exception) {
            return
        }
        accumulated += SystemClock.elapsedRealtime() - segmentStart
        state = RecState.PAUSED
        level = 0f
    }

    fun resume() {
        if (state != RecState.PAUSED) return
        try {
            if (activeFormat == RecFormat.WAV) wavPaused.set(false) else recorder?.resume()
        } catch (e: Exception) {
            return
        }
        segmentStart = SystemClock.elapsedRealtime()
        state = RecState.RECORDING
    }

    private fun finish(): Boolean {
        var ok = true
        if (activeFormat == RecFormat.WAV) {
            wavRunning.set(false)
            try {
                wavThread?.join(2000)
            } catch (_: Exception) {
            }
            wavThread = null
        } else {
            try {
                recorder?.stop()
            } catch (e: Exception) {
                ok = false
            }
            try {
                recorder?.release()
            } catch (_: Exception) {
            }
            recorder = null
        }
        return ok
    }

    fun stop() {
        if (state == RecState.IDLE) return
        val total = currentElapsed()
        val file = outFile
        val ok = finish()
        state = RecState.IDLE
        level = 0f
        elapsedMs = 0L
        if (ok && file != null && file.exists() && file.length() > 0 && total >= 300) {
            pending = PendingRecording(file, activeFormat, total)
        } else {
            file?.delete()
            error = "That recording was too short to keep."
        }
    }

    /** Stops without keeping anything (used when the app is closed). */
    fun abort() {
        if (state == RecState.IDLE) return
        val file = outFile
        finish()
        state = RecState.IDLE
        level = 0f
        file?.delete()
    }

    fun discardPending() {
        pending?.file?.delete()
        pending = null
    }
}

/* ───────────────────────────── Storage ───────────────────────────── */

internal data class RecordingItem(
    val id: String,
    val title: String,
    val album: String,
    val cover: String?,
    val file: String,
    val format: String,
    val durationMs: Long,
    val createdAt: Long
)

internal class RecordStore(context: Context) {
    private val root = File(context.filesDir, "records").apply { mkdirs() }
    private val audioDir = File(root, "audio").apply { mkdirs() }
    private val coverDir = File(root, "covers").apply { mkdirs() }
    private val metaFile = File(root, "library.json")

    var items by mutableStateOf(listOf<RecordingItem>())
        private set

    init {
        load()
    }

    fun audioFile(i: RecordingItem): File = File(audioDir, i.file)
    fun coverPath(i: RecordingItem): String? = i.cover?.let { File(coverDir, it).path }

    private fun load() {
        try {
            if (!metaFile.exists()) return
            val arr = JSONObject(metaFile.readText()).optJSONArray("items") ?: return
            val list = ArrayList<RecordingItem>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    RecordingItem(
                        id = o.getString("id"),
                        title = o.optString("title", "Recording"),
                        album = o.optString("album", ""),
                        cover = if (o.has("cover") && !o.isNull("cover")) o.getString("cover") else null,
                        file = o.getString("file"),
                        format = o.optString("format", "AAC"),
                        durationMs = o.optLong("durationMs", 0L),
                        createdAt = o.optLong("createdAt", 0L)
                    )
                )
            }
            items = list
        } catch (e: Exception) {
        }
    }

    private fun save() {
        try {
            val arr = JSONArray()
            for (i in items) {
                val o = JSONObject()
                    .put("id", i.id).put("title", i.title).put("album", i.album)
                    .put("file", i.file).put("format", i.format)
                    .put("durationMs", i.durationMs).put("createdAt", i.createdAt)
                if (i.cover != null) o.put("cover", i.cover)
                arr.put(o)
            }
            metaFile.writeText(JSONObject().put("items", arr).toString())
        } catch (e: Exception) {
        }
    }

    private fun storeCover(src: File): String? {
        val name = "c_" + UUID.randomUUID().toString().replace("-", "").take(10) + ".jpg"
        return try {
            src.copyTo(File(coverDir, name), overwrite = true)
            src.delete()
            name
        } catch (e: Exception) {
            null
        }
    }

    fun add(pending: PendingRecording, title: String, album: String, cover: File?) {
        val coverName = if (cover != null) storeCover(cover) else null
        val item = RecordingItem(
            id = UUID.randomUUID().toString().replace("-", "").take(10),
            title = title.trim().ifBlank { "Recording" },
            album = album.trim(),
            cover = coverName,
            file = pending.file.name,
            format = pending.format.name,
            durationMs = pending.durationMs,
            createdAt = System.currentTimeMillis()
        )
        items = listOf(item) + items
        save()
    }

    fun update(id: String, title: String, album: String, newCover: File?, removeCover: Boolean) {
        val old = items.firstOrNull { it.id == id } ?: return
        var coverName = old.cover
        if (newCover != null) {
            old.cover?.let { File(coverDir, it).delete() }
            coverName = storeCover(newCover)
        } else if (removeCover) {
            old.cover?.let { File(coverDir, it).delete() }
            coverName = null
        }
        items = items.map {
            if (it.id == id) it.copy(title = title.trim().ifBlank { "Recording" }, album = album.trim(), cover = coverName) else it
        }
        save()
    }

    fun delete(id: String) {
        val old = items.firstOrNull { it.id == id } ?: return
        audioFile(old).delete()
        old.cover?.let { File(coverDir, it).delete() }
        items = items.filter { it.id != id }
        save()
    }
}

/* ───────────────────────────── Playback ───────────────────────────── */

internal class AudioPlayer {
    var playingId by mutableStateOf<String?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableIntStateOf(0)
        private set
    var durationMs by mutableIntStateOf(0)
        private set
    private var mp: MediaPlayer? = null

    fun toggle(id: String, file: File) {
        val current = mp
        if (current != null && playingId == id) {
            try {
                if (isPlaying) {
                    current.pause()
                    isPlaying = false
                } else {
                    current.start()
                    isPlaying = true
                }
            } catch (e: Exception) {
                stop()
            }
            return
        }
        stop()
        try {
            val player = MediaPlayer()
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener {
                isPlaying = false
                positionMs = 0
            }
            player.prepare()
            durationMs = player.duration
            player.start()
            mp = player
            playingId = id
            isPlaying = true
            positionMs = 0
        } catch (e: Exception) {
            stop()
        }
    }

    fun seek(ms: Int) {
        try {
            mp?.seekTo(ms)
            positionMs = ms
        } catch (e: Exception) {
        }
    }

    fun tick() {
        val player = mp ?: return
        try {
            positionMs = player.currentPosition
        } catch (e: Exception) {
        }
    }

    fun stop() {
        try {
            mp?.stop()
        } catch (_: Exception) {
        }
        try {
            mp?.release()
        } catch (_: Exception) {
        }
        mp = null
        playingId = null
        isPlaying = false
        positionMs = 0
        durationMs = 0
    }
}

/* ───────────────────────────── Screen ───────────────────────────── */

@Composable
internal fun RecordScreen(p: Palette, engine: RecorderEngine, store: RecordStore, player: AudioPlayer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("") }
    var editId by remember { mutableStateOf<String?>(null) }
    var deleteId by remember { mutableStateOf<String?>(null) }
    var dialogCover by remember { mutableStateOf<File?>(null) }
    var saveAsId by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            player.stop()
            engine.start()
        } else {
            engine.error = "Microphone permission is needed to record."
        }
    }
    val coverPicker = rememberImagePicker(maxSide = 1200, multiple = false) { files ->
        dialogCover = files.firstOrNull()
    }
    val saveAsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/*")) { uri ->
        val id = saveAsId
        saveAsId = null
        val item = store.items.firstOrNull { it.id == id }
        if (uri != null && item != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            store.audioFile(item).inputStream().use { it.copyTo(out) }
                        }
                        true
                    } catch (e: Exception) {
                        false
                    }
                }
                status = if (ok) "Saved to the location you chose." else "Could not save the file."
            }
        }
    }

    Panel(p, "RECORD") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(p, "NEW RECORDING", Modifier.weight(1f), filled = tab == 0) { tab = 0 }
            PillButton(
                p, "MY RECORDINGS" + (if (store.items.isNotEmpty()) " (" + store.items.size + ")" else ""),
                Modifier.weight(1f), filled = tab == 1
            ) { tab = 1 }
        }
        Spacer(Modifier.height(18.dp))
        if (tab == 0) {
            RecordTab(p, engine) {
                if (engine.state == RecState.IDLE) {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        player.stop()
                        engine.start()
                    } else {
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                } else {
                    engine.stop()
                }
            }
        } else {
            LibraryTab(
                p, store, player, status,
                onShare = { item -> shareRecording(context, item, store.audioFile(item)) },
                onSaveAs = { item ->
                    saveAsId = item.id
                    try {
                        saveAsLauncher.launch(item.title.trim().ifBlank { "Recording" } + "." + store.audioFile(item).extension)
                    } catch (e: Exception) {
                        status = "No file manager available."
                    }
                },
                onEdit = { item ->
                    dialogCover = null
                    editId = item.id
                },
                onDelete = { item -> deleteId = item.id }
            )
        }
    }

    // save a freshly finished recording
    val pend = engine.pending
    if (pend != null) {
        DetailsDialog(
            p = p,
            heading = "SAVE RECORDING",
            saveLabel = "SAVE",
            negativeLabel = "DISCARD",
            dismissible = false,
            titleInit = "Recording " + SimpleDateFormat("MMM d, HH:mm", Locale.ENGLISH).format(Date()),
            albumInit = "",
            existingCover = null,
            newCover = dialogCover,
            subtitle = pend.format.label + " · " + formatDuration(pend.durationMs),
            onGallery = { coverPicker.gallery() },
            onCamera = { coverPicker.camera() },
            onSave = { title, album, _ ->
                store.add(pend, title, album, dialogCover)
                dialogCover = null
                engine.pending = null
                status = "Saved to My Recordings."
                tab = 1
            },
            onNegative = {
                dialogCover?.delete()
                dialogCover = null
                engine.discardPending()
            }
        )
    }

    // edit an existing recording
    val editItem = store.items.firstOrNull { it.id == editId }
    if (editItem != null) {
        DetailsDialog(
            p = p,
            heading = "EDIT DETAILS",
            saveLabel = "SAVE",
            negativeLabel = "CANCEL",
            dismissible = true,
            titleInit = editItem.title,
            albumInit = editItem.album,
            existingCover = store.coverPath(editItem),
            newCover = dialogCover,
            subtitle = null,
            onGallery = { coverPicker.gallery() },
            onCamera = { coverPicker.camera() },
            onSave = { title, album, removeCover ->
                store.update(editItem.id, title, album, dialogCover, removeCover)
                dialogCover = null
                editId = null
            },
            onNegative = {
                dialogCover?.delete()
                dialogCover = null
                editId = null
            }
        )
    }

    val delItem = store.items.firstOrNull { it.id == deleteId }
    if (delItem != null) {
        ConfirmDialog(
            p, "DELETE RECORDING", "Delete “" + delItem.title + "” permanently?", "DELETE",
            onConfirm = {
                if (player.playingId == delItem.id) player.stop()
                store.delete(delItem.id)
                deleteId = null
            },
            onDismiss = { deleteId = null }
        )
    }
}

@Composable
private fun RecordTab(p: Palette, engine: RecorderEngine, onMainButton: () -> Unit) {
    val busy = engine.state != RecState.IDLE
    val formats = RecFormat.values().filter { it != RecFormat.OPUS || Build.VERSION.SDK_INT >= 29 }

    Text("FORMAT", color = p.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
    Spacer(Modifier.height(8.dp))
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (f in formats) {
            ChoiceChip(p, f.label, engine.selFormat == f) { if (!busy) engine.selFormat = f }
        }
    }
    Spacer(Modifier.height(14.dp))
    Text("QUALITY", color = p.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
    Spacer(Modifier.height(8.dp))
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (q in RecQuality.values()) {
            ChoiceChip(p, q.label, engine.selQuality == q) { if (!busy) engine.selQuality = q }
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(
        qualityInfo(engine.selFormat, engine.selQuality),
        color = p.accent, fontSize = 12.sp, fontStyle = FontStyle.Italic
    )

    Spacer(Modifier.height(26.dp))
    Text(
        formatDuration(engine.elapsedMs), color = p.ink, fontSize = 60.sp, fontWeight = FontWeight.Light,
        modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
    )
    Text(
        when (engine.state) {
            RecState.IDLE -> "READY"
            RecState.RECORDING -> "● RECORDING"
            RecState.PAUSED -> "PAUSED"
        },
        color = if (engine.state == RecState.RECORDING) RecordRed else p.muted,
        fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
        modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(16.dp))
    LevelMeter(p, engine.level)
    Spacer(Modifier.height(22.dp))

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
            if (busy) {
                Box(
                    Modifier.size(56.dp).clip(CircleShape).border(1.dp, p.hairline, CircleShape).clickable {
                        if (engine.state == RecState.RECORDING) engine.pause() else engine.resume()
                    },
                    contentAlignment = Alignment.Center
                ) {
                    GlyphIcon(if (engine.state == RecState.RECORDING) Glyph.PAUSE else Glyph.PLAY, p.accent, 20.dp)
                }
            }
        }
        Box(
            Modifier.size(92.dp).clip(CircleShape).border(2.dp, p.goldBrush, CircleShape).clickable(onClick = onMainButton),
            contentAlignment = Alignment.Center
        ) {
            if (busy) GlyphIcon(Glyph.STOP, p.accent, 34.dp) else GlyphIcon(Glyph.RECORD, RecordRed, 56.dp)
        }
        Box(Modifier.size(60.dp))
    }
    Spacer(Modifier.height(18.dp))
    Text(
        "Tip: keep the app open while recording — it pauses automatically if you leave.",
        color = p.muted, fontSize = 11.sp, fontStyle = FontStyle.Italic,
        modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
    )
    if (engine.error.isNotBlank()) {
        Spacer(Modifier.height(8.dp))
        Text(
            engine.error, color = RecordRed, fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun LevelMeter(p: Palette, level: Float) {
    Canvas(Modifier.fillMaxWidth().height(40.dp)) {
        val bars = 32
        val gap = 4.dp.toPx()
        val bw = (size.width - gap * (bars - 1)) / bars
        for (i in 0 until bars) {
            val frac = (i + 1) / bars.toFloat()
            val active = frac <= level
            val bh = size.height * (0.30f + 0.70f * frac)
            val x = i * (bw + gap)
            drawRoundRect(
                color = if (active) p.accent else p.muted.copy(alpha = 0.22f),
                topLeft = Offset(x, size.height - bh),
                size = Size(bw, bh),
                cornerRadius = CornerRadius(bw / 2f, bw / 2f)
            )
        }
    }
}

@Composable
private fun LibraryTab(
    p: Palette,
    store: RecordStore,
    player: AudioPlayer,
    status: String,
    onShare: (RecordingItem) -> Unit,
    onSaveAs: (RecordingItem) -> Unit,
    onEdit: (RecordingItem) -> Unit,
    onDelete: (RecordingItem) -> Unit
) {
    var expandedId by remember { mutableStateOf<String?>(null) }
    if (status.isNotEmpty()) {
        Text(status, color = p.accent, fontSize = 12.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
    }
    if (store.items.isEmpty()) {
        Text(
            "No recordings yet.", color = p.ink, fontSize = 16.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp)
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Record your playing, add a title, album name and cover art, then keep it here or share it.",
            color = p.muted, fontSize = 13.sp, fontStyle = FontStyle.Italic, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        return
    }
    val noAlbum = "Singles"
    val groups = store.items.groupBy { it.album.ifBlank { noAlbum } }
    val albumNames = groups.keys.sortedWith(compareBy({ it == noAlbum }, { it.lowercase() }))
    for (album in albumNames) {
        val tracks = groups[album].orEmpty()
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumb(
                p, tracks.firstNotNullOfOrNull { store.coverPath(it) },
                Modifier.size(44.dp), maxSide = 160, glyph = "♫"
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                EllipsisText(album, p.accent, 15f, FontWeight.Bold)
                Text(
                    (if (tracks.size == 1) "1 track" else tracks.size.toString() + " tracks"),
                    color = p.muted, fontSize = 11.sp
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        for (item in tracks) {
            RecordingRow(
                p, item, store, player,
                expanded = expandedId == item.id,
                onToggle = { expandedId = if (expandedId == item.id) null else item.id },
                onShare = { onShare(item) },
                onSaveAs = { onSaveAs(item) },
                onEdit = { onEdit(item) },
                onDelete = { onDelete(item) }
            )
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun RecordingRow(
    p: Palette,
    item: RecordingItem,
    store: RecordStore,
    player: AudioPlayer,
    expanded: Boolean,
    onToggle: () -> Unit,
    onShare: () -> Unit,
    onSaveAs: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    val isThis = player.playingId == item.id
    val playing = isThis && player.isPlaying
    val format = try {
        RecFormat.valueOf(item.format)
    } catch (e: Exception) {
        RecFormat.AAC
    }
    Column(
        Modifier.fillMaxWidth().clip(shape).border(1.dp, if (isThis) p.accent else p.hairline, shape)
            .clickable(onClick = onToggle).padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Thumb(p, store.coverPath(item), Modifier.size(52.dp), maxSide = 200, glyph = "♪")
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                EllipsisText(item.title, p.ink, 15f, FontWeight.SemiBold)
                Text(
                    format.ext.uppercase() + " · " + formatDuration(item.durationMs) + " · " +
                        SimpleDateFormat("MMM d", Locale.ENGLISH).format(Date(item.createdAt)),
                    color = p.muted, fontSize = 11.sp, maxLines = 1
                )
            }
            Box(
                Modifier.size(42.dp).clip(CircleShape).background(p.goldBrush)
                    .clickable { player.toggle(item.id, store.audioFile(item)) },
                contentAlignment = Alignment.Center
            ) {
                GlyphIcon(if (playing) Glyph.PAUSE else Glyph.PLAY, p.onGold, 18.dp)
            }
        }
        if (isThis) {
            Spacer(Modifier.height(6.dp))
            val dur = max(player.durationMs, 1)
            Slider(
                value = player.positionMs.coerceIn(0, dur).toFloat(),
                onValueChange = { player.seek(it.toInt()) },
                valueRange = 0f..dur.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = p.accent,
                    activeTrackColor = p.accent,
                    inactiveTrackColor = p.muted.copy(alpha = 0.25f)
                )
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatDuration(player.positionMs.toLong()), color = p.muted, fontSize = 11.sp)
                Text(formatDuration(player.durationMs.toLong()), color = p.muted, fontSize = 11.sp)
            }
        }
        if (expanded) {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(p, "SHARE", Modifier.weight(1f), filled = true, onClick = onShare)
                PillButton(p, "SAVE AS", Modifier.weight(1f), onClick = onSaveAs)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(p, "EDIT", Modifier.weight(1f), onClick = onEdit)
                PillButton(p, "DELETE", Modifier.weight(1f), onClick = onDelete)
            }
        }
    }
}

@Composable
private fun DetailsDialog(
    p: Palette,
    heading: String,
    saveLabel: String,
    negativeLabel: String,
    dismissible: Boolean,
    titleInit: String,
    albumInit: String,
    existingCover: String?,
    newCover: File?,
    subtitle: String?,
    onGallery: () -> Unit,
    onCamera: () -> Unit,
    onSave: (title: String, album: String, removeCover: Boolean) -> Unit,
    onNegative: () -> Unit
) {
    var title by remember { mutableStateOf(titleInit) }
    var album by remember { mutableStateOf(albumInit) }
    var removeCover by remember { mutableStateOf(false) }
    val preview: String? = if (newCover != null) newCover.path else if (removeCover) null else existingCover

    LuxuryDialog(p, heading, onNegative, dismissible) {
        if (subtitle != null) {
            Text(subtitle, color = p.muted, fontSize = 12.sp, fontStyle = FontStyle.Italic)
            Spacer(Modifier.height(12.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Thumb(p, preview, Modifier.size(96.dp), maxSide = 400, glyph = "♫")
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ALBUM COVER", color = p.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(p, "PHONE", Modifier.weight(1f)) {
                        removeCover = false
                        onGallery()
                    }
                    PillButton(p, "CAMERA", Modifier.weight(1f)) {
                        removeCover = false
                        onCamera()
                    }
                }
                if (preview != null) {
                    TextAction(p, "REMOVE COVER", color = p.muted) { removeCover = true }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("TITLE", color = p.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(6.dp))
        LuxuryTextField(p, title, { title = it }, "Song title")
        Spacer(Modifier.height(12.dp))
        Text("ALBUM", color = p.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(6.dp))
        LuxuryTextField(p, album, { album = it }, "Album name (optional)")
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(p, negativeLabel, Modifier.weight(1f), onClick = onNegative)
            PillButton(p, saveLabel, Modifier.weight(1f), filled = true) { onSave(title, album, removeCover) }
        }
    }
}

private fun shareRecording(context: Context, item: RecordingItem, file: File) {
    try {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val mime = when (file.extension.lowercase()) {
            "m4a" -> "audio/mp4"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "3gp" -> "audio/3gpp"
            else -> "audio/*"
        }
        val text = item.title + (if (item.album.isNotBlank()) " — " + item.album else "")
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, item.title)
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share recording"))
    } catch (e: Exception) {
    }
}
