import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val releaseStore = providers.environmentVariable("COACH_LARI_KEYSTORE")
val releaseStorePassword = providers.environmentVariable("COACH_LARI_STORE_PASSWORD")
val releaseKeyAlias = providers.environmentVariable("COACH_LARI_KEY_ALIAS")
val releaseKeyPassword = providers.environmentVariable("COACH_LARI_KEY_PASSWORD")

android {
    namespace = "id.coachlari.wear"
    compileSdk = 36
    defaultConfig {
        applicationId = "id.coachlari.app"
        minSdk = 33
        targetSdk = 35
        versionCode = 201
        versionName = "0.2.0"
    }

    buildFeatures { buildConfig = true }
    flavorDimensions += "environment"
    productFlavors {
        create("demo") {
            dimension = "environment"
            applicationIdSuffix = ".demo"
            buildConfigField("boolean", "DEMO", "true")
        }
        create("staging") {
            dimension = "environment"
            buildConfigField("boolean", "DEMO", "false")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    signingConfigs {
        if (listOf(releaseStore, releaseStorePassword, releaseKeyAlias, releaseKeyPassword).all { it.isPresent }) {
            create("upload") {
                storeFile = file(releaseStore.get())
                storePassword = releaseStorePassword.get()
                keyAlias = releaseKeyAlias.get()
                keyPassword = releaseKeyPassword.get()
            }
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("upload")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

kotlin {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

dependencies {
    implementation(project(":core"))
    implementation(libs.health.services)
    implementation(libs.coroutines.play)
    implementation(libs.activity.compose)
    implementation(libs.androidx.core)
    implementation(libs.lifecycle.runtime)
    implementation(libs.hilt.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.wear.material)
    implementation(libs.wear.foundation)
    implementation(libs.wear.ongoing)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
}
