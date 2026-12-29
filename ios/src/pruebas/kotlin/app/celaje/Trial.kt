package app.celaje

import app.celaje.data.Notices
import java.io.File
import platform.Foundation.NSProcessInfo

/** Prepara la app cuando la abre una prueba: `CONTRALUZ_PRUEBA` dice cuál. Solo existe en la versión de desarrollo. */
internal object Trial {
    private fun env(n: String) = NSProcessInfo.processInfo.environment[n] as? String

    fun prepare(app: ContraluzApp) {
        when (env("CONTRALUZ_PRUEBA")) {
            // Mide el motor y lo propio de iOS sin tocar la pantalla.
            "medidas" -> {
                fresh(app)
                app.updates.fetch = { null }
                background { Checks(app, File(env("CONTRALUZ_FOTOS")!!), File(env("CONTRALUZ_SALIDA")!!)).run() }
            }
            // Recorrido de la interfaz, sin red y en español.
            "recorrido" -> {
                fresh(app)
                app.updates.fetch = { null }
            }
            "aviso" -> {
                fresh(app)
                val versions = ArrayDeque(listOf("99.0.0", "99.1.0"))
                app.updates.fetch = {
                    val v = if (versions.size > 1) versions.removeFirst() else versions.first()
                    """{"tag_name":"v$v","html_url":"https://github.com/a/b/releases/tag/v$v","body":"- Pinceles más rápidos\n- Máscaras que se combinan",
                        "assets":[{"name":"${Notices.PACKAGE}","size":181000000}]}"""
                }
            }
        }
    }

    private fun fresh(app: ContraluzApp) {
        Texts.language = "es"
        app.settings.guideSeen = true
        app.openRouter = { FakeOpenRouter() }
        app.settings.apiKey = "prueba"
    }
}
