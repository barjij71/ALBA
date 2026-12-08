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
rootProject.name = "alba-new"
include(":alba-app", ":alba-core", ":alba-voice", ":alba-ai", ":alba-gateway", ":alba-memory", ":alba-integrations")
