import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

plugins {
    id("readylytics.kotlin-quality-conventions")
}

pluginManager.withPlugin("com.android.library") {
    extensions.configure<KotlinAndroidProjectExtension> {
        jvmToolchain(17)
    }
}
