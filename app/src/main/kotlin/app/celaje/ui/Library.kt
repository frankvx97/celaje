package app.celaje.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import app.celaje.ContraluzApp
import app.celaje.R
import app.celaje.data.ExportOptions
import app.celaje.data.Photo
import app.celaje.data.Photos
import app.celaje.model.Edit
import app.celaje.plural
import app.celaje.render.Exporter
import app.celaje.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LibraryModel(app: Application) : AndroidViewModel(app) {
    private val host = app as ContraluzApp
    var photos by mutableStateOf<List<Photo>>(emptyList())
        private set
    var edited by mutableStateOf<List<Photo>>(emptyList())
        private set
    var editedUris by mutableStateOf<Set<Uri>>(emptySet())
        private set
    var album by mutableStateOf<String?>(null)
    var onlyEdited by mutableStateOf(false)
    var selection by mutableStateOf<Set<Uri>>(emptySet())
    var message by mutableStateOf<Toast?>(null)
    var busy by mutableStateOf<String?>(null)
        private set
    var version by mutableIntStateOf(0)
        private set
    val canPaste get() = host.clipboard != null

    private val cache = object : LruCache<String, Bitmap>(96 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun refresh() {
        viewModelScope.launch {
            val (g, e) = withContext(Dispatchers.IO) {
                runCatching { Photos.gallery(getApplication()) }.getOrDefault(emptyList()) to host.store.edited()
            }
            photos = g
            edited = e.map { Photo(Uri.parse(it.uri), it.updated, "") }
            editedUris = edited.map { it.uri }.toSet()
            cache.evictAll()
            version++
        }
    }

    val albums get() = photos.groupingBy { it.album }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    val visible get() = if (onlyEdited) edited else album?.let { a -> photos.filter { it.album == a } } ?: photos

    suspend fun thumb(uri: Uri): Bitmap? {
        val key = uri.toString()
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            (if (uri in editedUris) host.store.thumb(uri) else null)
                ?: runCatching { Photos.thumbnail(getApplication(), uri, 384) }.getOrNull()
        }?.also { cache.put(key, it) }
    }

    fun toggle(u: Uri) { selection = if (u in selection) selection - u else selection + u }

    private fun batch(label: String, done: (Int) -> String, work: (Uri) -> Unit) {
        val list = selection.toList()
        selection = emptySet()
        viewModelScope.launch {
            var ok = 0
            list.forEachIndexed { i, u ->
                busy = str(R.string.batch_progress, label, i + 1, list.size)
                withContext(Dispatchers.Default) { runCatching { work(u) } }.onSuccess { ok++ }
            }
            busy = null
            message = if (ok == list.size) success(done(ok)) else warning(str(R.string.batch_errors, done(ok), list.size - ok))
            refresh()
        }
    }

    fun paste() {
        val look = host.clipboard ?: return
        batch(str(R.string.batch_pasting), { plural(R.plurals.photos_adjusted, it) }) { u ->
            val e = host.store.load(u).withLook(look)
            val small = Photos.decode(getApplication(), host.store.source(u, e), 800)
            val maps = host.store.loadMaps(host.store.source(u, e))
            host.store.save(u, e, Exporter.render(getApplication<Application>().assets, small, e, maps, 640))
        }
    }

    fun reset() = batch(str(R.string.batch_resetting), { plural(R.plurals.photos_reset, it) }) { u -> host.store.save(u, Edit(), null) }

    fun export() = batch(str(R.string.batch_exporting), { plural(R.plurals.photos_exported, it, Photos.ALBUM) }) { u ->
        Export.run(getApplication(), u, host.store.load(u), ExportOptions())
    }
}

private val PERMISSIONS = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        Manifest.permission.ACCESS_MEDIA_LOCATION,
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.ACCESS_MEDIA_LOCATION)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION)
}

@Composable
fun LibraryScreen(model: LibraryModel, onOpen: (Uri) -> Unit, onSettings: () -> Unit) {
    val context = LocalContext.current
    fun granted() = PERMISSIONS.any {
        it != Manifest.permission.ACCESS_MEDIA_LOCATION &&
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
    var allowed by remember { mutableStateOf(granted()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = granted()
        model.refresh()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) runCatching { Photos.import(context, u) }.onSuccess(onOpen)
            .onFailure { model.message = failure(str(R.string.photo_open_failed_short)) }
    }
    fun pick() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    LifecycleResumeEffect(Unit) {
        allowed = granted()
        model.refresh()
        onPauseOrDispose { }
    }
    val selecting = model.selection.isNotEmpty()
    BackHandler(selecting) { model.selection = emptySet() }

    Box(Modifier.fillMaxSize().background(Ink.back)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (selecting) {
                    Text(if (model.selection.size == 1) str(R.string.selected_one) else str(R.string.selected_many, model.selection.size), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), color = Ink.text)
                    IconAction(Icons.Rounded.Close, str(R.string.selection_cancel)) { model.selection = emptySet() }
                } else {
                    Text("Contraluz", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f), color = Ink.text)
                    IconAction(Icons.Rounded.AddPhotoAlternate, str(R.string.photo_pick)) { pick() }
                    IconAction(Icons.Rounded.Settings, str(R.string.settings), onClick = onSettings)
                }
            }
            if (!selecting) UpdateBanner()
            if (allowed || model.edited.isNotEmpty()) {
                ChipRow {
                    Chip(str(R.string.filter_all), !model.onlyEdited && model.album == null) { model.onlyEdited = false; model.album = null }
                    if (model.edited.isNotEmpty()) Chip(str(R.string.filter_edited), model.onlyEdited) { model.onlyEdited = true; model.album = null }
                    model.albums.forEach { a -> Chip(a, !model.onlyEdited && model.album == a) { model.onlyEdited = false; model.album = a } }
                }
            }
            when {
                model.visible.isNotEmpty() -> PhotoGrid(model, selecting, onOpen)
                !allowed -> Welcome(
                    str(R.string.welcome_title), str(R.string.welcome_body),
                    str(R.string.welcome_allow), { ask.launch(PERMISSIONS) }, str(R.string.welcome_pick), ::pick,
                )
                else -> Welcome(str(R.string.empty_title), str(R.string.empty_body), str(R.string.photo_pick), ::pick, null) {}
            }
        }
        if (selecting) Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Ink.panel).navigationBarsPadding().padding(8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            ToolButton(Icons.Rounded.ContentPaste, str(R.string.paste), enabled = model.canPaste) { model.paste() }
            ToolButton(Icons.Rounded.IosShare, str(R.string.export)) { model.export() }
            ToolButton(Icons.Rounded.RestartAlt, str(R.string.reset)) { model.reset() }
        }
        Working(model.busy, -1f)
        ToastHost(model.message, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) { model.message = null }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoGrid(model: LibraryModel, selecting: Boolean, onOpen: (Uri) -> Unit) = LazyVerticalGrid(
    GridCells.Adaptive(112.dp), Modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = 2.dp, end = 2.dp, bottom = 96.dp),
    horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
) {
    items(model.visible, key = { it.uri.toString() }) { p ->
        val chosen = p.uri in model.selection
        val image by produceState<Bitmap?>(null, p.uri, model.version) { value = model.thumb(p.uri) }
        Box(
            Modifier
                .aspectRatio(1f)
                .background(Ink.panel)
                .combinedClickable(
                    onClick = { if (selecting) model.toggle(p.uri) else onOpen(p.uri) },
                    onLongClick = { model.toggle(p.uri) },
                )
                .semantics { contentDescription = if (chosen) str(R.string.photo_selected) else str(R.string.photo) },
        ) {
            image?.let {
                Image(
                    it.asImageBitmap(), null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().then(if (chosen) Modifier.padding(10.dp).clip(RoundedCornerShape(10.dp)) else Modifier),
                )
            }
            if (p.uri in model.editedUris && !model.onlyEdited) Icon(
                Icons.Rounded.Tune, str(R.string.edited), tint = Ink.text,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Ink.back.copy(alpha = 0.6f), CircleShape).padding(4.dp).size(13.dp),
            )
            if (selecting) Box(
                Modifier.align(Alignment.TopEnd).padding(7.dp).size(22.dp)
                    .background(if (chosen) Ink.accent else Ink.back.copy(alpha = 0.35f), CircleShape)
                    .border(1.5.dp, if (chosen) Ink.accent else Ink.text, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (chosen) Icon(Icons.Rounded.Check, null, Modifier.size(15.dp), tint = Ink.back) }
        }
    }
}

@Composable
private fun Welcome(title: String, body: String, action: String, onAction: () -> Unit, second: String?, onSecond: () -> Unit) = Column(
    Modifier.fillMaxSize().padding(horizontal = 36.dp),
    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
) {
    Box(Modifier.size(84.dp).background(Ink.dusk, CircleShape))
    Spacer(Modifier.height(28.dp))
    Text(title, style = MaterialTheme.typography.titleLarge, color = Ink.text, textAlign = TextAlign.Center)
    Spacer(Modifier.height(10.dp))
    Text(body, style = MaterialTheme.typography.bodyMedium, color = Ink.soft, textAlign = TextAlign.Center)
    Spacer(Modifier.height(28.dp))
    PrimaryButton(action, onClick = onAction)
    if (second != null) {
        Spacer(Modifier.height(12.dp))
        QuietButton(second, onClick = onSecond)
    }
}
