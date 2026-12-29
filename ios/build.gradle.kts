import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

// La app de iOS. Compila los mismos archivos que la de Android (app/src/main/kotlin) más lo propio de iOS; ver README.md.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
}

val shared = rootDir.resolve("../app/src/main")
val appVersion = providers.fileContents(layout.projectDirectory.file("../gradle.properties")).asText
    .map { text -> text.lines().first { it.startsWith("contraluz.version=") }.substringAfter('=').trim() }
val published = providers.gradleProperty("contraluz.version").orElse(appVersion)

/** Pasa los textos de Android (res/values) a Kotlin, para que las dos apps digan exactamente lo mismo. */
abstract class GenerateTexts : DefaultTask() {
    @get:InputDirectory abstract val res: DirectoryProperty
    /** Los que en iOS dicen otra cosa. */
    @get:InputDirectory abstract val own: DirectoryProperty
    @get:Input abstract val version: Property<String>
    @get:OutputDirectory abstract val out: DirectoryProperty

    private fun read(folder: String): Pair<Map<String, String>, Map<String, Map<String, String>>> {
        val (all, many) = read(res, folder)
        val (mine, manyMine) = read(own, folder)
        check(all.keys.containsAll(mine.keys) && many.keys.containsAll(manyMine.keys)) { "ios/res tiene textos que no están en app/src/main/res" }
        return all + mine to many + manyMine
    }

    private fun read(from: DirectoryProperty, folder: String): Pair<Map<String, String>, Map<String, Map<String, String>>> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(from.file("$folder/strings.xml").get().asFile).documentElement
        fun children(e: Element, tag: String) = e.getElementsByTagName(tag).let { l -> (0 until l.length).map { l.item(it) as Element } }
        return children(root, "string").associate { it.getAttribute("name") to plain(it.textContent) } to
            children(root, "plurals").associate { p -> p.getAttribute("name") to children(p, "item").associate { it.getAttribute("quantity") to plain(it.textContent) } }
    }

    /** Quita los escapes propios de los recursos de Android. */
    private fun plain(s: String): String {
        val t = s.trim().replace(Regex("\\s*\n\\s*"), " ").removeSurrounding("\"")
        return Regex("""\\(u[0-9a-fA-F]{4}|.)""").replace(t) { m ->
            when (val c = m.groupValues[1]) {
                "n" -> "\n"
                "t" -> "\t"
                else -> if (c.length == 5) c.drop(1).toInt(16).toChar().toString() else c
            }
        }
    }

    private fun quote(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$").replace("\n", "\\n").replace("\t", "\\t") + "\""

    @TaskAction
    fun run() {
        val (en, enMany) = read("values")
        val (es, esMany) = read("values-es")
        val names = en.keys.toList()
        val many = enMany.keys.toList()
        val dir = out.get().asFile.resolve("app/celaje").apply { mkdirs() }
        dir.resolve("R.kt").writeText(buildString {
            appendLine("@file:Suppress(\"ClassName\", \"ConstPropertyName\")\npackage app.celaje\n")
            appendLine("/** Generado a partir de app/src/main/res. No editar. */\nobject R {")
            appendLine("    object string {")
            names.forEachIndexed { i, n -> appendLine("        const val $n = $i") }
            appendLine("    }\n    object plurals {")
            many.forEachIndexed { i, n -> appendLine("        const val $n = $i") }
            appendLine("    }\n    object font {\n        const val manrope = \"manrope\"\n    }\n}\n")
            for ((lang, table) in listOf("EN" to en, "ES" to es))
                appendLine("internal val STRINGS_$lang = arrayOf(\n" + names.joinToString("") { "    " + quote(table[it] ?: en.getValue(it)) + ",\n" } + ")\n")
            for ((lang, table) in listOf("EN" to enMany, "ES" to esMany))
                appendLine("internal val PLURALS_$lang = arrayOf(\n" + many.joinToString("") { n ->
                    val p = table[n] ?: enMany.getValue(n)
                    "    " + quote(p.getValue("one")) + " to " + quote(p.getValue("other")) + ",\n"
                } + ")\n")
        })
        val (major, minor, patch) = version.get().split(".").map(String::toInt)
        dir.resolve("BuildConfig.kt").writeText(
            "package app.celaje\n\nobject BuildConfig {\n    const val VERSION_NAME = ${quote(version.get())}\n" +
                "    const val VERSION_CODE = ${major * 1_000_000 + minor * 1_000 + patch}\n}\n",
        )
    }
}

val generateTexts by tasks.registering(GenerateTexts::class) {
    res = shared.resolve("res")
    own = rootDir.resolve("res")
    version = published
    out = layout.buildDirectory.dir("generated/textos")
}

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "Nucleo"
            isStatic = true
            binaryOption("bundleId", "app.celaje.nucleo")
            // Sin optimizar es demasiado lento para revelar fotos: también se optimiza al desarrollar.
            optimized = true
            debuggable = false
        }
    }
    sourceSets {
        iosMain {
            kotlin.srcDir(shared.resolve("kotlin"))
            kotlin.srcDir(generateTexts)
            // Las pruebas viajan dentro de la app, menos en la que se publica.
            if (providers.environmentVariable("CONFIGURATION").orNull == "Release") kotlin.srcDir("src/publicar/kotlin")
            else kotlin.srcDirs("src/pruebas/kotlin", "../app/src/pruebas/kotlin")
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.ui)
                implementation(libs.jb.icons)
                implementation(libs.jb.backhandler)
                implementation(libs.jb.viewmodel)
                implementation(libs.jb.lifecycle)
                implementation(libs.serialization.json)
            }
        }
        all {
            languageSettings.optIn("kotlinx.cinterop.ExperimentalForeignApi")
            languageSettings.optIn("kotlinx.cinterop.BetaInteropApi")
            languageSettings.optIn("kotlin.experimental.ExperimentalNativeApi")
        }
    }
}
