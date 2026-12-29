// Prueba aislada: compila para iOS los archivos reales de la app, sin copiarlos ni cambiarlos.
plugins {
    kotlin("multiplatform") version "2.2.21"
    kotlin("plugin.compose") version "2.2.21"
    kotlin("plugin.serialization") version "2.2.21"
    id("org.jetbrains.compose") version "1.10.3"
}

kotlin {
    listOf(iosSimulatorArm64(), iosArm64()).forEach {
        it.binaries.executable { entryPoint = "prueba.main"; baseName = "Contraluz" }
    }
    sourceSets {
        iosMain {
            kotlin.srcDir("../app/src/main/kotlin")
            kotlin.include(
                "prueba/**", "sustitutos/**",
                "app/celaje/model/**",
                *listOf("MaskProgram", "MaskRaster", "Geometry", "Filters", "AutoTune", "Analysis", "Gl", "PhotoRenderer")
                    .map { "app/celaje/render/$it.kt" }.toTypedArray(),
                *listOf("Theme", "Controls", "Toasts").map { "app/celaje/ui/$it.kt" }.toTypedArray(),
            )
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.ui)
                implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
            }
        }
        all {
            languageSettings.optIn("kotlinx.cinterop.ExperimentalForeignApi")
            languageSettings.optIn("kotlin.experimental.ExperimentalNativeApi")
        }
    }
}
