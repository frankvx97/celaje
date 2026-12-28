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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import app.celaje.data.Photos

enum class Screen { Library, Editor, Settings }

@Composable
fun ContraluzRoot(incoming: Uri?, consumed: () -> Unit) = ContraluzTheme {
    val context = LocalContext.current
    val editor: EditorModel = viewModel()
    val library: LibraryModel = viewModel()
    var screen by rememberSaveable { mutableStateOf(Screen.Library) }
    var back by rememberSaveable { mutableStateOf(Screen.Library) }

    fun edit(uri: Uri) {
        editor.open(uri)
        screen = Screen.Editor
    }

    CrashNotice()

    // Si Android cerró el proceso, no hay foto abierta que mostrar.
    LaunchedEffect(Unit) { if (screen == Screen.Editor && editor.uri == null && incoming == null) screen = Screen.Library }
    LaunchedEffect(incoming) {
        if (incoming == null) return@LaunchedEffect
        runCatching { Photos.import(context, incoming) }
            .onSuccess { u -> if (editor.uri != null) editor.close { edit(u) } else edit(u) }
            .onFailure { library.message = "No se pudo abrir esa foto" }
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
                SettingsScreen { screen = back }
            }
        }
    }
}
