package com.nightaura.nighttuner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max

internal object ImageUtil {
    private val cache = LruCache<String, ImageBitmap>(48)

    private fun exifRotation(path: String): Int {
        return try {
            when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } catch (e: Exception) {
            0
        }
    }

    /** Decodes an image, applies EXIF rotation, and keeps its longest side <= maxSide. */
    fun decode(path: String, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeFile(path, opts) ?: return null
        var out = bmp
        val rotation = exifRotation(path)
        if (rotation != 0) {
            val m = Matrix().apply { postRotate(rotation.toFloat()) }
            out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        val longest = max(out.width, out.height)
        if (longest > maxSide) {
            val s = maxSide.toFloat() / longest
            out = Bitmap.createScaledBitmap(
                out,
                (out.width * s).toInt().coerceAtLeast(1),
                (out.height * s).toInt().coerceAtLeast(1),
                true
            )
        }
        return out
    }

    fun cached(path: String, maxSide: Int): ImageBitmap? = cache.get("$path|$maxSide")

    fun loadCached(path: String, maxSide: Int): ImageBitmap? {
        val key = "$path|$maxSide"
        cache.get(key)?.let { return it }
        val bmp = decode(path, maxSide)?.asImageBitmap() ?: return null
        cache.put(key, bmp)
        return bmp
    }

    /** Normalises any image file into a rotated, size-limited JPEG in the cache folder. */
    fun process(context: Context, src: File, maxSide: Int): File? {
        return try {
            val bmp = decode(src.path, maxSide) ?: return null
            val out = File(context.cacheDir, "img_${UUID.randomUUID()}.jpg")
            FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            out
        } catch (e: Exception) {
            null
        }
    }

    fun uriToTemp(context: Context, uri: Uri, maxSide: Int): File? {
        val raw = File(context.cacheDir, "raw_${UUID.randomUUID()}")
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(raw).use { output -> input.copyTo(output) }
            } ?: return null
            process(context, raw, maxSide)
        } catch (e: Exception) {
            null
        } finally {
            raw.delete()
        }
    }
}

@Composable
internal fun rememberBitmap(path: String?, maxSide: Int): ImageBitmap? {
    val state = produceState<ImageBitmap?>(
        initialValue = if (path == null) null else ImageUtil.cached(path, maxSide),
        key1 = path,
        key2 = maxSide
    ) {
        value = if (path == null) null else withContext(Dispatchers.IO) { ImageUtil.loadCached(path, maxSide) }
    }
    return state.value
}

internal class ImagePicker(val gallery: () -> Unit, val camera: () -> Unit)

/**
 * Lets the user pick images from the phone (gallery / files) or take a photo with the camera.
 * Every result is delivered as a normalised temporary JPEG file.
 */
@Composable
internal fun rememberImagePicker(
    maxSide: Int,
    multiple: Boolean = false,
    onPicked: (List<File>) -> Unit
): ImagePicker {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest = rememberUpdatedState(onPicked)
    var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }

    val singleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val f = withContext(Dispatchers.IO) { ImageUtil.uriToTemp(context, uri, maxSide) }
                if (f != null) latest.value(listOf(f))
            }
        }
    }
    val multiLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val files = withContext(Dispatchers.IO) { uris.mapNotNull { ImageUtil.uriToTemp(context, it, maxSide) } }
                if (files.isNotEmpty()) latest.value(files)
            }
        }
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok: Boolean ->
        val path = cameraPath
        cameraPath = null
        if (ok && path != null) {
            scope.launch {
                val raw = File(path)
                val f = withContext(Dispatchers.IO) {
                    val processed = ImageUtil.process(context, raw, maxSide)
                    raw.delete()
                    processed
                }
                if (f != null) latest.value(listOf(f))
            }
        }
    }

    return remember(multiple) {
        ImagePicker(
            gallery = {
                try {
                    if (multiple) multiLauncher.launch("image/*") else singleLauncher.launch("image/*")
                } catch (e: Exception) {
                }
            },
            camera = {
                try {
                    val dir = File(context.cacheDir, "camera").apply { mkdirs() }
                    val file = File(dir, "cam_${UUID.randomUUID()}.jpg")
                    cameraPath = file.absolutePath
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    cameraLauncher.launch(uri)
                } catch (e: Exception) {
                }
            }
        )
    }
}
