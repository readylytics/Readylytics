plugins {
    id("readylytics.android-library-conventions")
}

android {
    namespace = "app.readylytics.health.core.testing"
}

dependencies {
    api(project(":core:model"))
    implementation(libs.kotlinx.coroutines.android)
}
