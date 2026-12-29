package prueba

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.celaje.model.Edit
import app.celaje.model.Params
import app.celaje.model.Presets
import app.celaje.ui.*

/** Editor mínimo hecho con los controles reales de la app. [hoja] abre la hoja inferior de iOS. */
@Composable
fun Pantalla(motor: Motor, aviso: Boolean, hoja: () -> Unit) = ContraluzTheme {
    var edit by remember { mutableStateOf(Presets.builtIn.first { it.id == "Atardecer/Celaje" }.applyTo(Edit(), 1f)) }
    var toast by remember { mutableStateOf(if (aviso) success("Foto guardada en la galería") else null) }
    val vista = remember(edit) { motor.ver(edit, 1100).imagen().toComposeImageBitmap() }
    Column(Modifier.fillMaxSize().background(Ink.back).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Image(vista, "Foto", Modifier.fillMaxSize())
            ToastHost(toast, Modifier.align(Alignment.BottomCenter)) { toast = null }
        }
        Column(Modifier.background(Ink.panel)) {
            for (p in listOf(Params.exposure, Params.contrast, Params.temp))
                ParamSlider(p, edit[p], {}, { edit = edit.set(p, it) }, {})
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ToolButton(Icons.Rounded.LightMode, "Luz", selected = true) {}
                ToolButton(Icons.Rounded.Palette, "Color") {}
                ToolButton(Icons.Rounded.Tonality, "Máscaras") {}
                ToolButton(Icons.Rounded.AutoAwesome, "IA", onClick = hoja)
            }
        }
    }
}

/** El mismo contenido compartido, dentro de la hoja nativa. */
@Composable
fun Hoja() = ContraluzTheme {
    var texto by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(Ink.panel).padding(top = 12.dp())) {
        SheetHeader("Editar con IA", null, {}, "Marca una zona o describe el cambio")
        PromptField(texto, "Quita el poste del fondo", "Pedido", Modifier.fillMaxWidth().padding(horizontal = 20.dp(), vertical = 12.dp())) { texto = it }
        ChipRow { Chip("Sujeto", true) {}; Chip("Cielo", false) {}; Chip("Pincel", false) {} }
        PrimaryButton("Generar", Modifier.fillMaxWidth().padding(20.dp())) {}
    }
}

private fun Int.dp() = androidx.compose.ui.unit.Dp(toFloat())
