pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
// Both the app and buildSrc target the same JDK 17 provided by setup-java in CI.
// Keep toolchain discovery local so configuration needs no remote JDK resolver.

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "OpenNOWAndroid"
include(":app")
