import java.util.Properties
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

val local = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
fun config(key: String, default: String = ""): String =
    providers.environmentVariable(key).orNull ?: local.getProperty(key) ?: default
fun localValue(key: String, default: String = ""): String =
    "\"" + config(key, default).replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "id.coachlari.phone"
    compileSdk = 36
    defaultConfig {
        applicationId = "id.coachlari.app"
        minSdk = 31
        targetSdk = 36
        versionCode = 200
        versionName = "0.2.0"
    }

    buildFeatures { buildConfig = true }
    flavorDimensions += "environment"
    productFlavors {
        create("demo") {
            dimension = "environment"
            applicationIdSuffix = ".demo"
            buildConfigField("boolean", "DEMO", "true")
            for (key in listOf("FIREBASE_APP_ID", "FIREBASE_PROJECT_ID", "FIREBASE_API_KEY", "GOOGLE_WEB_CLIENT_ID", "MAPS_API_KEY")) {
                buildConfigField("String", key, "\"\"")
            }
            manifestPlaceholders["coachLariMapsKey"] = ""
            buildConfigField("String", "EMULATOR_HOST", localValue("COACH_LARI_EMULATOR_HOST", "10.0.2.2"))
        }
        create("staging") {
            dimension = "environment"
            buildConfigField("boolean", "DEMO", "false")
            buildConfigField("String", "EMULATOR_HOST", "\"\"")
            for (key in listOf("FIREBASE_APP_ID", "FIREBASE_PROJECT_ID", "FIREBASE_API_KEY", "GOOGLE_WEB_CLIENT_ID", "MAPS_API_KEY")) {
                buildConfigField("String", key, localValue("COACH_LARI_$key"))
            }
            manifestPlaceholders["coachLariMapsKey"] = config("COACH_LARI_MAPS_API_KEY")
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
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.functions)
    implementation(libs.location)
    implementation(libs.maps)
    implementation(libs.credentials)
    implementation(libs.credentials.play)
    implementation(libs.googleid)
    implementation(libs.work)
    implementation(libs.wearable)
    implementation(libs.coroutines.play)
    implementation(libs.activity.compose)
    implementation(libs.androidx.core)
    implementation(libs.lifecycle.runtime)
    implementation(libs.hilt.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
}
