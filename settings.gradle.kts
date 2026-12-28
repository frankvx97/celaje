pluginManagement {
    repositories {
        google()
        // Copia de Maven Central en Google: el original limita las descargas de los servidores de CI.
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Copia de Maven Central en Google: el original limita las descargas de los servidores de CI.
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
    }
}
rootProject.name = "Contraluz"
include(":app")
