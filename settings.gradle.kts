pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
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

rootProject.name = "zlo-mobile"

include(":app")
include(":core:model")
include(":core:ui")
include(":core:net")
include(":feature:connect")
include(":feature:inbox")
include(":feature:thread")
include(":feature:inspector")
include(":feature:notify")

// The trial in Blood, an app of its own beside the real one: `blood/README.md`. Only with -Pblood, for it needs a library built first.
if (providers.gradleProperty("blood").isPresent) include(":blood")
