pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "ZeroPlayer"
// En el ordenador con Windows (GitHub Actions) solo hace falta la versión de escritorio.
if (System.getenv("ONLY_DESKTOP") == null) include(":app")
include(":desktop")
