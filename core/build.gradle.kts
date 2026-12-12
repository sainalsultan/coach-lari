import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "id.coachlari.core"
    compileSdk = 36
    defaultConfig { minSdk = 31 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

dependencies {
    api(libs.room.runtime)
    ksp(libs.room.compiler)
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
    testImplementation(libs.robolectric)
}


tasks.withType<Test>().configureEach {
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    providers.environmentVariable("COACH_LARI_ROBOLECTRIC_DIR").orNull?.let {
        systemProperty("robolectric.dependency.dir", it)
    }
}
