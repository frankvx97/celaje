package app.celaje

import android.app.Application
import app.celaje.ai.SceneAnalyzer
import app.celaje.data.Settings
import app.celaje.data.Store
import app.celaje.model.Edit

class CelajeApp : Application() {
    val store by lazy { Store(this) }
    val settings by lazy { Settings(this) }
    val scene by lazy { SceneAnalyzer(this) }

    /** Ajustes copiados, para pegarlos en otras fotos. */
    var clipboard: Edit? = null
}
