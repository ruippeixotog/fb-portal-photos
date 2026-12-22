import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val fbProps = Properties().apply {
    val f = rootProject.file("facebook.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun quoted(value: String?) = "\"" + (value ?: "") + "\""

android {
    namespace = "net.ruippeixotog.metaportalfbphotos"
    compileSdk = 35

    defaultConfig {
        applicationId = "net.ruippeixotog.metaportalfbphotos"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        buildConfigField("String", "FB_APP_ID", quoted(fbProps.getProperty("fb.appId")))
        buildConfigField("String", "FB_CLIENT_TOKEN", quoted(fbProps.getProperty("fb.clientToken")))
        buildConfigField("String", "FB_GRAPH_VERSION", quoted("v27.0"))
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Signed with the debug key so the APK can be sideloaded without a keystore.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.google.zxing:core:3.5.3")
}
