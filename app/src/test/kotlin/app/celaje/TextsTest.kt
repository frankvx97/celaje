package app.celaje

import app.celaje.model.Edit
import app.celaje.model.Params
import app.celaje.model.Presets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Los dos idiomas tienen los mismos textos y ninguno quedó escrito en el código. */
@RunWith(RobolectricTestRunner::class)
class TextsTest {
    private fun read(folder: String): Map<String, String> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml")).documentElement
        fun all(tag: String) = root.getElementsByTagName(tag).let { l -> (0 until l.length).map { l.item(it) as Element } }
        val plurals = all("plurals").flatMap { p ->
            p.getElementsByTagName("item").let { l -> (0 until l.length).map { l.item(it) as Element } }
                .associate { "${p.getAttribute("name")}/${it.getAttribute("quantity")}" to it.textContent }.toList()
        }
        return all("string").associate { it.getAttribute("name") to it.textContent } + plurals
    }

    @Test
    fun everyTextIsInBothLanguages() {
        val en = read("values")
        // El español tiene además la forma «many», que el inglés no usa.
        val es = read("values-es").filterKeys { !it.endsWith("/many") }
        assertEquals(en.keys, es.keys)
        val holes = Regex("%\\d\\$[sd]")
        for ((k, v) in en) assertEquals(k, holes.findAll(v).map { it.value }.toSet(), holes.findAll(es.getValue(k)).map { it.value }.toSet())
    }

    /** Solo detecta lo que lleva tildes, eñes o comillas españolas, que es casi cualquier frase. */
    @Test
    fun noTextIsWrittenInTheCode() {
        // Bitácora técnica, errores internos, ids de los presets e instrucciones para la IA: no son textos de la interfaz.
        val internal = Regex("""diary\.|guarded\(|Log\.\w\(|check\(|label = "|const val MINE|Extra\.Role\.\w+ to|IOException\("GitHub""")
        val found = File("src/main/kotlin").walk().filter { it.extension == "kt" && it.name !in setOf("Diary.kt", "Gl.kt", "Presets.kt", "PhotoView.kt", "Texts.kt") }.flatMap { f ->
            f.readText().replace(Regex("\"\"\".*?\"\"\"", RegexOption.DOT_MATCHES_ALL), "").lines()
                .filter { l -> !l.trimStart().startsWith("*") && !l.trimStart().startsWith("//") && !l.trimStart().startsWith("/*") }
                .filter { l -> Regex("\"[^\"]*[áéíóúñ¿¡«»][^\"]*\"").containsMatchIn(l.substringBefore(" // ")) && !internal.containsMatchIn(l) }
                .map { "${f.name}: ${it.trim()}" }
        }.toList()
        assertEquals("Pásalos a res/values y res/values-es", emptyList<String>(), found)
    }

    @Test
    fun theChosenLanguageWinsOverThePhone() {
        assertEquals("Exposición", Params.exposure.label)
        Texts.language = "en"
        assertEquals("Exposure", Params.exposure.label)
        assertEquals("en", Texts.language)
        Texts.language = null
        assertEquals("Exposición", Params.exposure.label)
    }

    /** Antes de Android 13 lo recuerda la app. */
    @Test
    @Config(sdk = [30])
    fun olderPhonesRememberTheLanguage() {
        Texts.language = "en"
        Texts.init(RuntimeEnvironment.getApplication())
        assertEquals("Exposure", Params.exposure.label)
        assertEquals("en", Texts.override()!!.locales[0].language)
    }

    @Test
    @Config(qualifiers = "fr")
    fun otherLanguagesReadEnglish() = assertEquals("Exposure", Params.exposure.label)

    @Test
    @Config(qualifiers = "en")
    fun presetsKeepTheirIdInEveryLanguage() {
        val p = Presets.builtIn.first { it.id == "Atardecer/Celaje" }
        assertEquals("Afterglow", p.title)
        assertEquals("Sunset", Presets.groupTitle(p.group))
        assertTrue(Presets.builtIn.all { it.title.isNotBlank() })
        assertEquals("Atardecer/Celaje", p.applyTo(Edit(), 1f).preset)
    }
}
