package app.celaje

import android.app.Application
import app.celaje.ai.ModelCatalog
import app.celaje.ai.OpenRouter
import app.celaje.ai.SceneAnalyzer
import app.celaje.data.Diary
import app.celaje.data.Settings
import app.celaje.data.Store
import app.celaje.data.Updates
import app.celaje.model.Edit
import app.celaje.render.Device
import java.io.File
import kotlin.concurrent.thread

class ContraluzApp : Application() {
    lateinit var diary: Diary
        private set
    val store by lazy { Store(this) }
    val settings by lazy { Settings(this) }
    val scene by lazy { SceneAnalyzer(this, diary) }
    val updates by lazy { Updates(this) }
    val models by lazy { ModelCatalog(this) }

    /** Las pruebas lo cambian para no usar la red. */
    var openRouter: (String) -> OpenRouter = ::OpenRouter

    /** Ajustes copiados, para pegarlos en otras fotos. */
    var clipboard: Edit? = null

    override fun onCreate() {
        super.onCreate()
        Device.init(this)
        diary = Diary(this).also { it.install() }
        updates.schedule()
        // Hasta la 0.5.0 quedaba aquí una copia de los modelos de IA, de unos 150 MB.
        thread { File(noBackupFilesDir, "models-v1").deleteRecursively() }
    }
}
