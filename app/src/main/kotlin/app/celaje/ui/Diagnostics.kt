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
import app.celaje.R
import app.celaje.str

private fun shareReport(c: Context) {
    val text = (c.applicationContext as ContraluzApp).diary.report()
    c.startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                .putExtra(Intent.EXTRA_SUBJECT, str(R.string.report_subject)),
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
        str(R.string.crash_title),
        str(R.string.crash_body),
        str(R.string.report_share), { open = false },
    ) { open = false; shareReport(context) }
}

/** Sección de Ajustes para compartir el informe en cualquier momento. */
@Composable
fun DiagnosticsSection() {
    val context = LocalContext.current
    Text(str(R.string.diagnostics), style = MaterialTheme.typography.titleMedium, color = Ink.text)
    Text(
        str(R.string.diagnostics_note),
        style = MaterialTheme.typography.bodyMedium, color = Ink.soft,
    )
    QuietButton(str(R.string.report_share)) { shareReport(context) }
}
