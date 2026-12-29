package app.celaje

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.IntentCompat
import app.celaje.ui.ContraluzRoot

class MainActivity : ComponentActivity() {
    private val incoming = mutableStateOf<Uri?>(null)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        Texts.override()?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        if (savedInstanceState == null) receive(intent)
        setContent { ContraluzRoot(incoming.value) { incoming.value = null } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    private fun receive(i: Intent?) {
        if (i?.action == SHOW_UPDATE) (application as ContraluzApp).updates.run { showing = available != null }
        incoming.value = when (i?.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)
            Intent.ACTION_EDIT, Intent.ACTION_VIEW -> i.data
            else -> return
        }
    }

    companion object {
        const val SHOW_UPDATE = "app.celaje.SHOW_UPDATE"
    }
}
