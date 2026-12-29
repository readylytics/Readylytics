import org.gradle.testing.jacoco.tasks.JacocoCoverageVerification
import org.gradle.testing.jacoco.tasks.JacocoReport

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.androidx.baselineprofile) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.androidx.room) apply false
    alias(libs.plugins.protobuf) apply false
    alias(libs.plugins.google.oss.licenses) apply false
    alias(libs.plugins.play.publisher) apply false
    jacoco
}

// Keep the whole material3 group aligned. Vico's transitive
// org.jetbrains.compose.material3 redirect would otherwise leave the
// androidx.compose.material3 atomic group on 1.5.0-alpha17, whose
// OutlinedTextField CustomStyle API is binary-incompatible with foundation
// 1.12.0 (AbstractMethodError mid-attach, half-attached nodes crash
// composition teardown). Pin the group to the newest 1.5.0-alpha compiled
// against foundation 1.12 (alpha25); older alphas predate the foundation
// CustomStyle.applyStyle method and newer ones (alpha26+) drop
// ExposedDropdownMenu, which the app still uses.
val material3Version = libs.versions.material3.get()
subprojects {
    configurations.configureEach {
        resolutionStrategy.force(
            "androidx.compose.material3:material3:$material3Version",
            "androidx.compose.material3:material3-android:$material3Version",
            "androidx.compose.material3:material3-adaptive-navigation-suite:$material3Version",
            "androidx.compose.material3:material3-adaptive-navigation-suite-android:$material3Version",
        )
    }
}

// Robolectric downloads its Android jars itself when tests start, bypassing Gradle's repositories
// and cache. Its default host, repo1.maven.org, rate-limits those ~150 MB files (HTTP 429), which
// fails every Robolectric test class. Use Google's Maven Central mirror, which serves the same files.
subprojects {
    tasks.withType<Test>().configureEach {
        systemProperty("robolectric.dependency.repo.id", "google-maven-central-mirror")
        systemProperty(
            "robolectric.dependency.repo.url",
            "https://maven-central.storage-download.googleapis.com/maven2",
        )
    }
}

val coverageProjects = listOf(
    ":app",
    ":core:model", ":core:database-schema", ":core:scoring", ":core:database", ":core:healthconnect",
    ":core:designsystem", ":core:ui",
    ":feature:about", ":feature:insights", ":feature:sleep", ":feature:workouts",
    ":feature:vitals", ":feature:dashboard", ":feature:settings", ":feature:onboarding",
)
val coverageExclusions = listOf(
    "**/R.class",
    "**/R$*.class",
    "**/BuildConfig.*",
    "**/Manifest*.*",
    "**/*Test*.*",
    "android/**/*.*",
    "**/hilt_aggregated_deps/**",
    "**/*_HiltModules*",
    "**/*_MembersInjector*",
    "**/*Hilt_*",
    "**/*_Factory*",
    "**/Dagger*Component*.*",
    "**/*ComposableSingletons*",
    "**/*_Impl*",
    "**/databinding/**",
    "**/di/**",
    "**/*Proto*.*",
    "**/*Serializer*.*",
    "**/*\$WhenMappings.*",
    // Android Application/Activity classes
    "app/readylytics/health/HealthDashboardApplication*",
    "app/readylytics/health/MainActivity*",
    "app/readylytics/health/PrivacyRationaleActivity*",
    // Compose-only UI packages and libraries
    "**/feature/about/**",
    "**/feature/insights/**",
    "**/feature/sleep/**",
    "**/feature/workouts/**",
    "**/feature/vitals/**",
    "**/feature/dashboard/**",
    "**/feature/settings/**",
    "**/feature/onboarding/**",
    "**/core/designsystem/**",
    "**/core/ui/**",
    "**/ui/navigation/**",
    "**/ui/scaffold/**",
    "**/ui/sync/**",
    "**/health/util/**",
)
// JVM modules write classes and execution data to different places than Android modules.
val jvmProjects = setOf(":core:model", ":core:scoring")
val coveredProjects = coverageProjects.map(::project)
val coveredClasses = coveredProjects.map { module ->
    val classes =
        if (module.path in jvmProjects) {
            "classes/kotlin/main"
        } else {
            "intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"
        }
    module.fileTree("${module.layout.buildDirectory.get()}/$classes") {
        exclude(coverageExclusions)
    }
}
val coveredSources = coveredProjects.flatMap { module ->
    listOf(module.file("src/main/kotlin"), module.file("src/main/java"))
}
val coveredExecutionData = coveredProjects.map { module ->
    val executionData =
        if (module.path in jvmProjects) {
            "jacoco/test.exec"
        } else {
            "outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTest.exec"
        }
    module.file("${module.layout.buildDirectory.get()}/$executionData")
}

tasks.register<JacocoReport>("jacocoTestReport") {
    dependsOn(coverageProjects.map { "$it:testDebugUnitTest" })
    sourceDirectories.setFrom(coveredSources)
    classDirectories.setFrom(coveredClasses)
    executionData.setFrom(coveredExecutionData.filter(File::exists))
    reports {
        xml.required.set(true)
        html.required.set(true)
        xml.outputLocation.set(layout.buildDirectory.file("reports/jacoco/jacocoTestReport/jacocoTestReport.xml"))
        html.outputLocation.set(layout.buildDirectory.dir("reports/jacoco/jacocoTestReport/html"))
    }
}

tasks.register<JacocoCoverageVerification>("jacocoCoverageVerification") {
    dependsOn("jacocoTestReport")
    sourceDirectories.setFrom(coveredSources)
    classDirectories.setFrom(coveredClasses)
    executionData.setFrom(coveredExecutionData.filter(File::exists))
    violationRules {
        rule { limit { counter = "INSTRUCTION"; value = "COVEREDRATIO"; minimum = "0.30".toBigDecimal() } }
        rule {
            element = "PACKAGE"
            // Daily scoring is measured here, not per module: its Room-backed tests live in core:database.
            includes = listOf(
                "app.readylytics.health.workers",
                "app.readylytics.health.core.scoring.domain.dailysummary",
                "app.readylytics.health.core.scoring.domain.dailysummary.recommendation",
            )
            limit { counter = "LINE"; value = "COVEREDRATIO"; minimum = "0.60".toBigDecimal() }
        }
    }
}
