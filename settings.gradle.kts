pluginManagement {
    includeBuild("build-logic")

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
    resolutionStrategy {
        eachPlugin {
            if (requested.id.id == "com.google.android.gms.oss-licenses-plugin") {
                useModule("com.google.android.gms:oss-licenses-plugin:${requested.version}")
            }
        }
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Readylytics"
include(":app")
include(":benchmark")
include(":database-benchmark")
include(":feature:about")
include(":feature:dashboard")
include(":feature:insights")
include(":feature:onboarding")
include(":feature:settings")
include(":feature:sleep")
include(":feature:vitals")
include(":feature:workouts")
include(":core:model")
include(":core:database-schema")
include(":core:scoring")
include(":core:database")
include(":core:healthconnect")
include(":core:designsystem")
include(":core:ui")
include(":core:testing")
