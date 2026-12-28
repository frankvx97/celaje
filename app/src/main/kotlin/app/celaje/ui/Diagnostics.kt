package app.celaje.ui

import android.content.Context
import android.content.Intent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.celaje.ContraluzApp

private fun shareReport(c: Context) {
    val text = (c.applicationContext as ContraluzApp).diary.report()
    c.startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                .putExtra(Intent.EXTRA_SUBJECT, "Informe de Contraluz"),
            null,
        ),
    )
}

/** Aviso al volver a abrir la app después de un cierre inesperado. */
@Composable
fun CrashNotice() {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf((context.applicationContext as ContraluzApp).diary.lastCrash != null) }
    if (open) ConfirmDialog(
        "Contraluz se cerró de forma inesperada",
        "Tus ediciones están guardadas. Puedes compartir un informe técnico para corregir el problema. No incluye tus fotos ni tu clave.",
        "Compartir informe", { open = false },
    ) { open = false; shareReport(context) }
}

/** Sección de Ajustes para compartir el informe en cualquier momento. */
@Composable
fun DiagnosticsSection() {
    val context = LocalContext.current
    Text("Diagnóstico", style = MaterialTheme.typography.titleMedium, color = Ink.text)
    Text(
        "Si algo se cierra o va lento, comparte este informe. Incluye el modelo del teléfono, los tiempos y los errores, nunca tus fotos ni tu clave.",
        style = MaterialTheme.typography.bodyMedium, color = Ink.soft,
    )
    QuietButton("Compartir informe") { shareReport(context) }
}
