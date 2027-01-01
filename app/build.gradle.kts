import com.github.triplet.gradle.androidpublisher.ReleaseStatus
import io.gitlab.arturbosch.detekt.Detekt
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.testing.Test
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension
import readylytics.buildlogic.DebugInstallIdentity

val releaseSigningEnvironmentVariables =
    listOf(
        "READYLYTICS_UPLOAD_STORE_FILE",
        "READYLYTICS_UPLOAD_STORE_PASSWORD",
        "READYLYTICS_UPLOAD_KEY_ALIAS",
        "READYLYTICS_UPLOAD_KEY_PASSWORD",
        "READYLYTICS_UPLOAD_CERT_SHA256",
    )

val releaseSigningEnvironmentValues =
    releaseSigningEnvironmentVariables.associateWith {
        providers
            .environmentVariable(it)
            .orNull
            ?.trim()
            .orEmpty()
    }

val releaseUploadSigningReady =
    releaseSigningEnvironmentVariables
        .dropLast(1)
        .all { releaseSigningEnvironmentValues.getValue(it).isNotBlank() }

abstract class VerifyReleaseSigningInputsTask : DefaultTask() {
    @get:Input
    abstract val signingInputs: MapProperty<String, String>

    @TaskAction
    fun verify() {
        val missingVariables =
            signingInputs
                .get()
                .filterValues(String::isBlank)
                .keys
                .sorted()
        if (missingVariables.isNotEmpty()) {
            throw GradleException(
                "Missing required release signing environment variables: ${missingVariables.joinToString(", ")}",
            )
        }
    }
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.androidx.baselineprofile)
    alias(libs.plugins.detekt)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.androidx.room)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.protobuf)
    alias(libs.plugins.google.oss.licenses)
    alias(libs.plugins.play.publisher)
    id("kotlin-parcelize")
    id("jacoco")
}

fun envVar(name: String): String? = providers.environmentVariable(name).orNull

fun computeVersion(): Pair<Int, String> {
    val isCI = envVar("GITHUB_ACTIONS") == "true"
    val suppliedVersionCode = envVar("READYLYTICS_VERSION_CODE")
    val suppliedVersionName = envVar("READYLYTICS_VERSION_NAME")

    if ((suppliedVersionCode == null) != (suppliedVersionName == null)) {
        throw GradleException("READYLYTICS_VERSION_CODE and READYLYTICS_VERSION_NAME must be supplied together.")
    }
    if (suppliedVersionCode != null && suppliedVersionName != null) {
        val code =
            suppliedVersionCode.toIntOrNull()
                ?: throw GradleException("READYLYTICS_VERSION_CODE must be an integer.")
        require(code > 0) { "READYLYTICS_VERSION_CODE must be positive." }
        require(suppliedVersionName.isNotBlank()) { "READYLYTICS_VERSION_NAME must not be blank." }
        return Pair(code, suppliedVersionName)
    }

    val isTag = isCI && envVar("GITHUB_REF_TYPE") == "tag"
    val refName = envVar("GITHUB_REF_NAME") ?: ""
    val isReleaseTag = isTag && refName.matches(Regex("^v?\\d+\\.\\d+\\.\\d+$"))

    val baseVersionName = project.findProperty("baseVersionName")?.toString() ?: "0.1.0"

    return if (isReleaseTag) {
        val cleanTag = refName.removePrefix("v")
        val parts = cleanTag.split(".")
        val major = parts[0].toIntOrNull() ?: 1
        val minor = parts[1].toIntOrNull() ?: 0
        val patch = parts[2].toIntOrNull() ?: 0
        val code = major * 1000000 + minor * 10000 + patch
        Pair(code, cleanTag)
    } else if (isCI) {
        val runNumber = envVar("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        val code = 100000 + runNumber
        Pair(code, "$baseVersionName.$runNumber")
    } else {
        Pair(1, baseVersionName)
    }
}

val resolvedVersion = computeVersion()
val computedVersionCode = resolvedVersion.first
val computedVersionName = resolvedVersion.second

val rawHostname =
    providers
        .environmentVariable("COMPUTERNAME")
        .orElse(providers.environmentVariable("HOSTNAME"))
        .orElse(providers.systemProperty("user.name"))
        .orElse("device")
        .map(DebugInstallIdentity::stripMdnsSuffix)
val machineIdSegment = rawHostname.map(DebugInstallIdentity::sanitizeMachineId)

kotlin {
    jvmToolchain(17)
}

composeCompiler {
    stabilityConfigurationFiles.add(
        rootProject.layout.projectDirectory.file("compose_compiler_config.conf"),
    )
    // Metrics/reports are opt-in via -PenableComposeReports so normal builds pay zero extra I/O cost.
    if (project.hasProperty("enableComposeReports")) {
        metricsDestination.set(layout.buildDirectory.dir("compose-metrics"))
        reportsDestination.set(layout.buildDirectory.dir("compose-metrics"))
    }
}

android {
    namespace = "app.readylytics.health"
    compileSdk = 37

    signingConfigs {
        create("releaseUpload") {
            storeFile = providers.environmentVariable("READYLYTICS_UPLOAD_STORE_FILE").map(::file).orNull
            storePassword = providers.environmentVariable("READYLYTICS_UPLOAD_STORE_PASSWORD").orNull
            keyAlias = providers.environmentVariable("READYLYTICS_UPLOAD_KEY_ALIAS").orNull
            keyPassword = providers.environmentVariable("READYLYTICS_UPLOAD_KEY_PASSWORD").orNull
        }
    }

    defaultConfig {
        applicationId = "app.readylytics.health"
        minSdk = 26
        targetSdk = 37
        versionCode = computedVersionCode
        versionName = computedVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Routine `connectedDebugAndroidTest` sweep (CI and local) runs fast correctness tests
        // only. @LargeTest opts out heavy/perf-measurement instrumented tests (HealthConnectSeederTest,
        // the V7 migration microbenchmarks in databasebenchmark/) that either need a real Health
        // Connect provider or can never pass androidx.benchmark's environment checks under this
        // module's plain AndroidJUnitRunner. Run them explicitly, e.g.
        //   ./gradlew :app:connectedDebugAndroidTest \
        //     -Pandroid.testInstrumentationRunnerArguments.annotation=androidx.test.filters.LargeTest
        testInstrumentationRunnerArguments["notAnnotation"] = "androidx.test.filters.LargeTest"

        testOptions {
            // Unstubbed Android framework calls must throw, not silently return 0/null — a frozen
            // SystemClock had already left HealthDeviceRepository's 5-minute TTL untested.
            unitTests.isReturnDefaultValues = false
            unitTests.isIncludeAndroidResources = true
            // CleanArchTest parses every source file with the Kotlin PSI in a single forked JVM;
            // the default heap OOMs at the current repo size.
            unitTests.all { test -> test.maxHeapSize = "4g" }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (releaseUploadSigningReady) {
                signingConfig = signingConfigs.getByName("releaseUpload")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        debug {
            applicationIdSuffix = ".local.${machineIdSegment.get()}"
            versionNameSuffix = "-local"
            enableUnitTestCoverage = true
            resValue("string", "app_name", "Readylytics Local (${rawHostname.get()})")
        }
        create("benchmark") {
            initWith(buildTypes.getByName("release"))
            applicationIdSuffix = ".macrobenchmark"
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            matchingFallbacks += listOf("release")
        }
        create("nonMinifiedRelease") {
            initWith(buildTypes.getByName("release"))
            applicationIdSuffix = ".baselineprofile"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
    sourceSets {
        getByName("benchmark").apply {
            kotlin.directories.addAll(listOf("src/profileSupport/kotlin", "src/profileSeed/kotlin"))
            baselineProfiles {
                directories.add("src/release/generated/baselineProfiles")
            }
        }
        configureEach {
            when (name) {
                "nonMinifiedRelease" ->
                    kotlin.directories.addAll(listOf("src/profileSupport/kotlin", "src/profileSeed/kotlin"))
                "test" -> kotlin.directories.add("src/profileSeed/kotlin")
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
        resValues = true
    }
    lint {
        abortOnError = true
        warningsAsErrors = true
        xmlReport = true
        // Requires network dependency lookups that aren't meaningful/stable in CI.
        disable += listOf("NewerVersionAvailable")
        // "A newer AGP/Gradle or dependency version is available" is noise, not a bug: it must
        // never block a Play release, and in normal CI it should be visible without failing the
        // build. releasePipeline (set only by the release workflow) fully suppresses these;
        // otherwise they're downgraded to informational, which warningsAsErrors does not promote.
        val releasePipeline =
            providers.gradleProperty("readylytics.lint.releasePipeline").orElse("false").map(String::toBoolean)
        if (releasePipeline.get()) {
            disable += listOf("GradleDependency", "AndroidGradlePluginVersion")
        } else {
            informational += listOf("GradleDependency", "AndroidGradlePluginVersion")
        }
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.sources.kotlin?.addStaticSourceDirectory("src/releaseStubs/kotlin")
    }
}

baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
    dexLayoutOptimization = true
}

val verifyReleaseSigningInputs =
    tasks.register<VerifyReleaseSigningInputsTask>("verifyReleaseSigningInputs") {
        group = "verification"
        description = "Fails release artifact tasks when required signing inputs are missing."
        signingInputs.putAll(releaseSigningEnvironmentValues)
    }

listOf(
    "assembleRelease",
    "bundleRelease",
    "packageRelease",
    "packageReleaseBundle",
    "signReleaseBundle",
).forEach { taskName ->
    tasks.matching { it.name == taskName }.configureEach {
        dependsOn(verifyReleaseSigningInputs)
    }
}

room {
    // HealthDatabase lives in :core:database; its exported schemas are the ones
    // MigrationTestHelper needs as androidTest assets for tests in this module.
    schemaDirectory(rootDir.resolve("core/database/schemas").path)
}

play {
    useApplicationDefaultCredentials = true
    track.set("production")
    releaseStatus.set(ReleaseStatus.COMPLETED)
    defaultToAppBundles.set(true)
}

ktlint {
    version.set("1.5.0")
}

detekt {
    buildUponDefaultConfig = true
    allRules = false
    parallel = true
    config.setFrom(rootProject.layout.projectDirectory.file("config/detekt/detekt.yml"))
    // Per-module baseline — see the comment in readylytics.kotlin-quality-conventions.gradle.kts.
    baseline = layout.projectDirectory.file("detekt-baseline.xml").asFile
}

tasks.withType<Detekt>().configureEach {
    reports {
        html.required.set(true)
        xml.required.set(true)
        txt.required.set(false)
        sarif.required.set(true)
        html.outputLocation.set(layout.buildDirectory.file("reports/detekt/$name.html"))
        xml.outputLocation.set(layout.buildDirectory.file("reports/detekt/$name.xml"))
        sarif.outputLocation.set(layout.buildDirectory.file("reports/detekt/$name.sarif"))
    }
}

jacoco {
    toolVersion = "0.8.11"
}

protobuf {
    protoc {
        artifact =
            libs.protobuf.protoc
                .get()
                .toString()
    }
    generateProtoTasks {
        all().forEach { task ->
            task.builtins {
                register("java") {
                    option("lite")
                }
                register("kotlin") {
                    option("lite")
                }
            }
        }
    }
}

dependencies {
    implementation(project(":feature:about"))
    implementation(project(":feature:dashboard"))
    implementation(project(":feature:insights"))
    implementation(project(":feature:onboarding"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:sleep"))
    implementation(project(":feature:vitals"))
    implementation(project(":feature:workouts"))
    implementation(project(":core:model"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:ui"))
    implementation(project(":core:scoring"))
    implementation(project(":core:database"))
    implementation(project(":core:healthconnect"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.foundation.layout)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive.navigation)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.material)
    implementation(libs.material.color.utilities)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // Room
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    implementation(libs.room.ktx)
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.sqlite)
    // Room KSP for androidTest: prototype DAOs used by conflict-strategy research
    // (UpsertConflictStrategyInstrumentedTest) live in the androidTest source set.
    kspAndroidTest(libs.room.compiler)

    // DataStore
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.datastore)
    implementation(libs.protobuf.kotlin.lite)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // Health Connect
    implementation(libs.androidx.health.connect.client)

    // Lifecycle extras
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    // Navigation
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)

    // Serialization (type-safe nav destinations)
    implementation(libs.kotlinx.serialization.json)

    // Vico charts
    implementation(libs.vico.compose)
    implementation(libs.vico.compose.m3)

    implementation(libs.play.services.oss.licenses)

    // WorkManager + Hilt integration
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.hilt.work)
    implementation(libs.zip4j)
    ksp(libs.hilt.work.compiler)

    // Security
    implementation(libs.google.tink.android)

    // Installs the AOT baseline profile generated by BaselineProfileGenerator
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":benchmark"))

    // Storage is reached through core:model ports; only tests and the profile data seeder touch entities.
    testImplementation(project(":core:database-schema"))
    androidTestImplementation(project(":core:database-schema"))
    "benchmarkImplementation"(project(":core:database-schema"))
    "nonMinifiedReleaseImplementation"(project(":core:database-schema"))

    testImplementation(project(":core:testing"))
    testImplementation(libs.junit)
    testImplementation(kotlin("test"))
    testImplementation(libs.konsist)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.hilt.android.testing)
    testImplementation(libs.androidx.arch.core.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testRuntimeOnly(
        files(
            layout.buildDirectory.file(
                "intermediates/compile_app_classes_jar/debug/bundleDebugClassesToCompileJar/classes.jar",
            ),
        ),
    )
    kspTest(libs.hilt.compiler)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.mockk.android)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.compose.ui.test)
    androidTestImplementation(libs.play.services.stats)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.benchmark.junit4)
    // V7 migration benchmarks live here rather than in :database-benchmark because they need
    // :app's V7DatabaseMigrator; the shared fixtures come from :database-benchmark's main source set.
    androidTestImplementation(project(":database-benchmark"))
    androidTestImplementation(libs.sqlcipher.android)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// The architecture tests read these files directly. Without declaring them, Gradle would treat the
// tests as up to date, or reuse a cached result, when only a workflow or build file changed.
val architectureTestInputs =
    files(
        rootProject.fileTree(".github/workflows"),
        rootProject.file("settings.gradle.kts"),
        rootProject.allprojects.map { it.buildFile },
    )

tasks.withType<Test>().configureEach {
    inputs
        .files(
            architectureTestInputs,
        ).withPropertyName("architectureTestInputs")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    jvmArgs("-Xshare:off", "-Djdk.attach.allowAttachSelf=true")
    systemProperty("robolectric.coverage.enabled", "true")
    systemProperty("update.golden", providers.systemProperty("update.golden").getOrElse("false"))
    configure<JacocoTaskExtension> {
        isIncludeNoLocationClasses = true
        excludes = listOf("jdk.internal.*")
    }
}
