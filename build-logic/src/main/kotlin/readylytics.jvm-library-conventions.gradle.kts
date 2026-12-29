import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("readylytics.kotlin-quality-conventions")
    jacoco
}

java {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_1_8)
        // Without android.jar and Android lint, nothing else stops these modules from calling JDK
        // APIs that a minSdk 26 device doesn't have, such as Stream.toList().
        freeCompilerArgs.add("-Xjdk-release=1.8")
    }
}

// CI, the release workflow and the documented commands run `testDebugUnitTest` for the whole project.
// JVM modules only have `test`, so without this alias their tests would be left out silently.
tasks.register("testDebugUnitTest") {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Runs the unit tests of this JVM module."
    dependsOn(tasks.named("test"))
}
