plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val keystorePath = providers.environmentVariable("CONTRALUZ_KEYSTORE").orNull
val keystorePassword = providers.environmentVariable("CONTRALUZ_KEYSTORE_PASSWORD").orNull

// La versión vive en gradle.properties; el flujo de publicación la pasa con -Pcontraluz.version.
val appVersion = providers.gradleProperty("contraluz.version").get()
val (major, minor, patch) = appVersion.split(".").map(String::toInt)

android {
    namespace = "app.celaje"
    compileSdk = 36

    defaultConfig {
        // No cambiar: Android trataría la app como otra distinta y no podría actualizarse.
        applicationId = "app.celaje"
        minSdk = 29
        targetSdk = 36
        versionCode = major * 1_000_000 + minor * 1_000 + patch
        versionName = appVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Lo que solo existe en Android. Todo lo de src/main/kotlin lo compila también la app de iOS; ver ios/README.md.
    sourceSets.getByName("main").kotlin.srcDir("src/android/kotlin")
    // Las pruebas del motor que corren en los dos sistemas.
    sourceSets.getByName("androidTest").kotlin.srcDir("src/pruebas/kotlin")

    signingConfigs {
        if (keystorePath != null && keystorePassword != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = keystorePassword
                keyAlias = "celaje"
                keyPassword = keystorePassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            ndk { abiFilters += "arm64-v8a" }
            signingConfig = signingConfigs.findByName("release")
            // -PemulatorRelease: versión final instalable en el emulador de las pruebas.
            if (providers.gradleProperty("emulatorRelease").isPresent) {
                ndk { abiFilters += "x86_64" }
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources {
        // Desde Android 13, el idioma de la app también se elige en los ajustes del teléfono.
        generateLocaleConfig = true
        localeFilters += listOf("en", "es")
    }
    // El motor de IA va comprimido en el APK: son unos 18 MB menos en cada descarga.
    packaging { jniLibs { useLegacyPackaging = true } }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "3g"
            // La prueba con modelos reales solo corre si se pide; ver LiveTest y SceneTest.
            it.outputs.upToDateWhen { System.getenv("CONTRALUZ_LIVE") == null && System.getenv("CONTRALUZ_PHOTOS") == null }
            // Robolectric baja Android por su cuenta, sin usar los repositorios de Gradle.
            it.systemProperty("robolectric.dependency.repo.id", "maven-central-google")
            it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
        }
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.core.ktx)
    implementation(libs.exifinterface)
    implementation(libs.serialization.json)
    implementation(libs.onnxruntime)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.test)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.core)
    androidTestImplementation(libs.test.junit)
    androidTestImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
