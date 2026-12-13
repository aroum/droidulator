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

rootProject.name = "droidulator"
include(":app")
if (providers.gradleProperty("performanceBenchmarks").orNull == "true") {
    include(":macrobenchmark")
}

include(":android-common")
project(":android-common").projectDir = file("shared/android-common")
