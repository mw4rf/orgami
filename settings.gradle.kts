pluginManagement {
    repositories {
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

rootProject.name = "orgami"

// plan/ARCHITECTURE.md §1
include("org-core", "store", "engine", "app", "cli", "oracle")
