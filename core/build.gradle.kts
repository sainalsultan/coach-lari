plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "id.coachlari.core"
    compileSdk = 37
    compileSdkMinor = 2
    defaultConfig { minSdk = 31 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(libs.datastore)
    api(libs.lifecycle.viewmodel)
    api(libs.serialization)
    implementation(libs.androidx.core)
    implementation(libs.hilt.android)
    implementation(libs.work)
    implementation(libs.wearable)
    implementation(libs.coroutines.play)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
}
