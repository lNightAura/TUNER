package com.nightaura.nighttuner

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/* ───────────────────────────── Storage ───────────────────────────── */

internal data class MusicPage(val id: String, val title: String, val file: String)
internal data class MusicCategory(val id: String, val name: String, val pages: List<MusicPage>)

internal class MusicStore(context: Context) {
    private val dir = File(context.filesDir, "music").apply { mkdirs() }
    private val metaFile = File(dir, "library.json")

    var categories by mutableStateOf(listOf<MusicCategory>())
        private set

    init {
        load()
    }

    fun fileOf(page: MusicPage): File = File(dir, page.file)

    private fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(10)

    private fun load() {
        try {
            if (!metaFile.exists()) return
            val root = JSONObject(metaFile.readText())
            val cats = root.optJSONArray("categories") ?: return
            val list = ArrayList<MusicCategory>()
            for (i in 0 until cats.length()) {
                val c = cats.getJSONObject(i)
                val pages = ArrayList<MusicPage>()
                val ps = c.optJSONArray("pages")
                if (ps != null) {
                    for (j in 0 until ps.length()) {
                        val pg = ps.getJSONObject(j)
                        pages.add(MusicPage(pg.getString("id"), pg.optString("title", "Page"), pg.getString("file")))
                    }
                }
                list.add(MusicCategory(c.getString("id"), c.optString("name", "Untitled"), pages))
            }
            categories = list
        } catch (e: Exception) {
        }
    }

    private fun save() {
        try {
            val arr = JSONArray()
            for (c in categories) {
                val pa = JSONArray()
                for (pg in c.pages) {
                    pa.put(JSONObject().put("id", pg.id).put("title", pg.title).put("file", pg.file))
                }
                arr.put(JSONObject().put("id", c.id).put("name", c.name).put("pages", pa))
            }
            metaFile.writeText(JSONObject().put("categories", arr).toString())
        } catch (e: Exception) {
        }
    }

    fun addCategory(name: String): String {
        val id = newId()
        categories = categories + MusicCategory(id, name.trim(), emptyList())
        save()
        return id
    }

    fun renameCategory(id: String, name: String) {
        categories = categories.map { if (it.id == id) it.copy(name = name.trim()) else it }
        save()
    }

    fun deleteCategory(id: String) {
        categories.firstOrNull { it.id == id }?.pages?.forEach { fileOf(it).delete() }
        categories = categories.filter { it.id != id }
        save()
    }

    /** Moves a processed temp image into the library. Returns the new page id, or null on failure. */
    fun addPage(catId: String, tmp: File): String? {
        val cat = categories.firstOrNull { it.id == catId } ?: return null
        val id = newId()
        val name = "$id.jpg"
        return try {
            tmp.copyTo(File(dir, name), overwrite = true)
            tmp.delete()
            val page = MusicPage(id, "Page " + (cat.pages.size + 1), name)
            categories = categories.map { if (it.id == catId) it.copy(pages = it.pages + page) else it }
            save()
            id
        } catch (e: Exception) {
            null
        }
    }

    fun renamePage(catId: String, pageId: String, title: String) {
        categories = categories.map { c ->
            if (c.id == catId) c.copy(pages = c.pages.map { if (it.id == pageId) it.copy(title = title.trim()) else it }) else c
        }
        save()
    }

    fun deletePage(catId: String, pageId: String) {
        val page = categories.firstOrNull { it.id == catId }?.pages?.firstOrNull { it.id == pageId }
        if (page != null) fileOf(page).delete()
        categories = categories.map { c ->
            if (c.id == catId) c.copy(pages = c.pages.filter { it.id != pageId }) else c
        }
        save()
    }
}

/* ───────────────────────────── Screen ───────────────────────────── */

@Composable
internal fun MusicScreen(p: Palette, store: MusicStore) {
    var openCatId by remember { mutableStateOf<String?>(null) }
    var viewerIndex by remember { mutableStateOf<Int?>(null) }
    var showNewCategory by remember { mutableStateOf(false) }
    var renameCategoryId by remember { mutableStateOf<String?>(null) }
    var deleteCategoryId by remember { mutableStateOf<String?>(null) }
    var renamePageRef by remember { mutableStateOf<Pair<String, String>?>(null) }
    var deletePageRef by remember { mutableStateOf<Pair<String, String>?>(null) }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    val picker = rememberImagePicker(maxSide = 2600, multiple = true) { files ->
        val cat = openCatId
        if (cat != null) {
            scope.launch {
                val ids = withContext(Dispatchers.IO) { files.mapNotNull { store.addPage(cat, it) } }
                if (ids.size == 1) {
                    renamePageRef = Pair(cat, ids[0])
                    status = ""
                } else if (ids.size > 1) {
                    status = ids.size.toString() + " pages added. Tap a page to rename it."
                }
            }
        }
    }

    BackHandler(enabled = openCatId != null && viewerIndex == null) { openCatId = null }

    val categories = store.categories
    val openCat = categories.firstOrNull { it.id == openCatId }

    Panel(p, "MY MUSIC") {
        if (openCat == null) {
            GoldButton(p, "+  NEW CATEGORY") { showNewCategory = true }
            Spacer(Modifier.height(16.dp))
            if (categories.isEmpty()) {
                Text(
                    "Keep every song's tabs, chords and sheet music in one place.",
                    color = p.ink, fontSize = 15.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp)
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Create a category for a song or album — for example “Interstellar” or “Spanish Romance” — then add photos of its pages, taken with your camera or picked from your phone.",
                    color = p.muted, fontSize = 13.sp, fontStyle = FontStyle.Italic, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            val cardShape = RoundedCornerShape(18.dp)
            for (c in categories) {
                Row(
                    Modifier.fillMaxWidth().clip(cardShape).border(1.dp, p.hairline, cardShape)
                        .clickable {
                            status = ""
                            openCatId = c.id
                        }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Thumb(
                        p, c.pages.firstOrNull()?.let { store.fileOf(it).path },
                        Modifier.size(64.dp), maxSide = 200, glyph = "♬"
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        EllipsisText(c.name, p.ink, 16f, FontWeight.SemiBold)
                        Text(
                            if (c.pages.size == 1) "1 page" else c.pages.size.toString() + " pages",
                            color = p.muted, fontSize = 12.sp
                        )
                    }
                    Text("›", color = p.accent, fontSize = 24.sp)
                }
                Spacer(Modifier.height(10.dp))
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "‹  ALL", color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { openCatId = null }
                        .padding(end = 12.dp, top = 6.dp, bottom = 6.dp)
                )
                Spacer(Modifier.weight(1f))
                TextAction(p, "RENAME") { renameCategoryId = openCat.id }
                TextAction(p, "DELETE", color = RecordRed) { deleteCategoryId = openCat.id }
            }
            Text(openCat.name, color = p.ink, fontSize = 24.sp, fontWeight = FontWeight.Light, maxLines = 2)
            Text(
                if (openCat.pages.size == 1) "1 page" else openCat.pages.size.toString() + " pages",
                color = p.muted, fontSize = 12.sp
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(p, "TAKE PHOTO", Modifier.weight(1f), filled = true) { picker.camera() }
                PillButton(p, "FROM PHONE", Modifier.weight(1f)) { picker.gallery() }
            }
            if (status.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(status, color = p.accent, fontSize = 12.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(16.dp))
            if (openCat.pages.isEmpty()) {
                Text(
                    "No pages yet. Take a photo of a tab, chord chart or sheet music, or choose images from your phone.",
                    color = p.muted, fontSize = 13.sp, fontStyle = FontStyle.Italic, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                )
            }
            val indexed = openCat.pages.mapIndexed { i, pg -> i to pg }
            for (rowItems in indexed.chunked(2)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for ((i, page) in rowItems) {
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable { viewerIndex = i }
                        ) {
                            Thumb(
                                p, store.fileOf(page).path,
                                Modifier.fillMaxWidth().aspectRatio(0.78f), maxSide = 600, glyph = "♬"
                            )
                            Spacer(Modifier.height(6.dp))
                            EllipsisText(page.title, p.ink, 13f, FontWeight.Medium)
                        }
                    }
                    if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }

    // viewer
    val vIndex = viewerIndex
    if (vIndex != null && openCat != null && openCat.pages.isNotEmpty()) {
        PageViewer(
            p = p, store = store, cat = openCat,
            index = vIndex.coerceIn(0, openCat.pages.lastIndex),
            onIndex = { viewerIndex = it },
            onClose = { viewerIndex = null },
            onRename = { pg -> renamePageRef = Pair(openCat.id, pg.id) },
            onDelete = { pg -> deletePageRef = Pair(openCat.id, pg.id) }
        )
    }

    // dialogs
    if (showNewCategory) {
        NameDialog(p, "NEW CATEGORY", "", "e.g. Interstellar, Spanish Romance…", onConfirm = { name ->
            val id = store.addCategory(name)
            showNewCategory = false
            status = ""
            openCatId = id
        }, onDismiss = { showNewCategory = false })
    }
    val renameCat = categories.firstOrNull { it.id == renameCategoryId }
    if (renameCat != null) {
        NameDialog(p, "RENAME CATEGORY", renameCat.name, "Category name", onConfirm = { name ->
            store.renameCategory(renameCat.id, name)
            renameCategoryId = null
        }, onDismiss = { renameCategoryId = null })
    }
    val deleteCat = categories.firstOrNull { it.id == deleteCategoryId }
    if (deleteCat != null) {
        ConfirmDialog(
            p, "DELETE CATEGORY",
            "Delete “" + deleteCat.name + "” and all " + deleteCat.pages.size + " of its pages? This can't be undone.",
            "DELETE",
            onConfirm = {
                store.deleteCategory(deleteCat.id)
                deleteCategoryId = null
                openCatId = null
                viewerIndex = null
            },
            onDismiss = { deleteCategoryId = null }
        )
    }
    val renameRef = renamePageRef
    if (renameRef != null) {
        val pg = categories.firstOrNull { it.id == renameRef.first }?.pages?.firstOrNull { it.id == renameRef.second }
        if (pg != null) {
            NameDialog(p, "NAME THIS PAGE", pg.title, "Page name", onConfirm = { name ->
                store.renamePage(renameRef.first, renameRef.second, name)
                renamePageRef = null
            }, onDismiss = { renamePageRef = null })
        }
    }
    val deleteRef = deletePageRef
    if (deleteRef != null) {
        val pg = categories.firstOrNull { it.id == deleteRef.first }?.pages?.firstOrNull { it.id == deleteRef.second }
        if (pg != null) {
            ConfirmDialog(
                p, "DELETE PAGE", "Delete “" + pg.title + "”? This can't be undone.", "DELETE",
                onConfirm = {
                    store.deletePage(deleteRef.first, deleteRef.second)
                    deletePageRef = null
                    val remaining = (categories.firstOrNull { it.id == deleteRef.first }?.pages?.size ?: 1) - 1
                    if (remaining <= 0) viewerIndex = null
                    else viewerIndex = (viewerIndex ?: 0).coerceIn(0, remaining - 1)
                },
                onDismiss = { deletePageRef = null }
            )
        }
    }
}

/* ───────────────────────────── Full-screen viewer ───────────────────────────── */

@Composable
private fun PageViewer(
    p: Palette,
    store: MusicStore,
    cat: MusicCategory,
    index: Int,
    onIndex: (Int) -> Unit,
    onClose: () -> Unit,
    onRename: (MusicPage) -> Unit,
    onDelete: (MusicPage) -> Unit
) {
    val page = cat.pages[index]
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val bmp = rememberBitmap(store.fileOf(page).path, 2400)
            key(page.id) { ZoomableImage(bmp) }

            Row(
                Modifier.fillMaxWidth().statusBarsPadding().background(Color(0x99000000)).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "✕", color = Color.White, fontSize = 20.sp,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClose).padding(horizontal = 12.dp, vertical = 8.dp)
                )
                Column(Modifier.weight(1f)) {
                    EllipsisText(page.title, Color.White, 15f, FontWeight.SemiBold)
                    EllipsisText(cat.name, Color(0xFFBBBBBB), 11f)
                }
                TextAction(p, "RENAME") { onRename(page) }
                TextAction(p, "DELETE", color = RecordRed) { onDelete(page) }
            }

            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x99000000))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                PillButton(p, "‹  PREV") { if (index > 0) onIndex(index - 1) }
                Text(
                    (index + 1).toString() + " / " + cat.pages.size,
                    color = Color.White, fontSize = 13.sp, letterSpacing = 1.sp
                )
                PillButton(p, "NEXT  ›") { if (index < cat.pages.lastIndex) onIndex(index + 1) }
            }
        }
    }
}

@Composable
private fun ZoomableImage(bitmap: ImageBitmap?) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 6f)
                    offset = if (scale <= 1.01f) Offset.Zero else offset + pan
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1.2f) {
                        scale = 1f
                        offset = Offset.Zero
                    } else {
                        scale = 2.5f
                    }
                })
            },
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap, contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
            )
        }
    }
}
