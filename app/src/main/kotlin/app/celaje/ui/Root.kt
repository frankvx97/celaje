package app.celaje.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import app.celaje.ContraluzApp
import app.celaje.R
import app.celaje.data.Photos
import app.celaje.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

enum class Screen { Library, Editor, Settings }

@Composable
fun ContraluzRoot(incoming: Uri?, consumed: () -> Unit) = ContraluzTheme {
    val context = LocalContext.current
    val app = context.applicationContext as ContraluzApp
    val editor = viewModel { EditorModel(app) }
    val library = viewModel { LibraryModel(app) }
    val updates = app.updates
    val scope = rememberCoroutineScope()
    var screen by rememberSaveable { mutableStateOf(Screen.Library) }
    var back by rememberSaveable { mutableStateOf(Screen.Library) }

    fun edit(uri: Uri) {
        editor.open(uri)
        screen = Screen.Editor
    }

    // La guía sigue abierta aunque Android cierre la app mientras se crea la clave en el navegador.
    var reading by rememberSaveable { mutableStateOf<GuidePage?>(null) }
    var askKey by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Se abre sola la primera vez, y solo en la galería: nunca encima de una foto que se está editando.
        val first = !app.settings.guideSeen && incoming == null && screen == Screen.Library && editor.uri == null
        if (app.guide == null) app.guide = reading ?: if (first) GuidePage.Free else null
        snapshotFlow { app.guide }.collect { reading = it }
    }
    app.guide?.let { page ->
        fun close() { app.settings.guideSeen = true; app.guide = null }
        Guide(page, app.settings.apiKey != null, ::close) {
            close()
            askKey = true
            if (screen != Screen.Settings) { back = screen; screen = Screen.Settings }
        }
    }
    CrashNotice()
    UpdateSheet()
    // Se busca al abrir la app, al volver a ella y al cambiar de pantalla; Updates evita repetir la consulta muy seguido.
    LifecycleResumeEffect(screen) {
        val job = scope.launch(Dispatchers.IO) { runCatching { updates.check() } }
        onPauseOrDispose { job.cancel() }
    }

    // Si Android cerró el proceso, no hay foto abierta que mostrar.
    LaunchedEffect(Unit) { if (screen == Screen.Editor && editor.uri == null && incoming == null) screen = Screen.Library }
    LaunchedEffect(incoming) {
        if (incoming == null) return@LaunchedEffect
        runCatching { Photos.import(context, incoming) }
            .onSuccess { u -> if (editor.uri != null) editor.close { edit(u) } else edit(u) }
            .onFailure { library.message = failure(str(R.string.photo_open_failed_short)) }
        consumed()
    }

    AnimatedContent(
        screen, Modifier.fillMaxSize().background(Ink.back),
        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "pantalla",
    ) { s ->
        when (s) {
            Screen.Library -> LibraryScreen(library, ::edit) { back = Screen.Library; screen = Screen.Settings }
            Screen.Editor -> EditorScreen(
                editor,
                onClose = { editor.close { library.refresh(); screen = Screen.Library } },
                onSettings = { back = Screen.Editor; screen = Screen.Settings },
            )
            Screen.Settings -> {
                BackHandler { screen = back }
                SettingsScreen(askKey, { askKey = false }) { screen = back }
            }
        }
    }
}
