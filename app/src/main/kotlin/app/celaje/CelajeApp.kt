package app.celaje

import android.app.Application
import app.celaje.ai.SceneAnalyzer
import app.celaje.data.Diary
import app.celaje.data.Settings
import app.celaje.data.Store
import app.celaje.model.Edit
import app.celaje.render.Device

class CelajeApp : Application() {
    lateinit var diary: Diary
        private set
    val store by lazy { Store(this) }
    val settings by lazy { Settings(this) }
    val scene by lazy { SceneAnalyzer(this, diary) }

    /** Ajustes copiados, para pegarlos en otras fotos. */
    var clipboard: Edit? = null

    override fun onCreate() {
        super.onCreate()
        Device.init(this)
        diary = Diary(this).also { it.install() }
    }
}
