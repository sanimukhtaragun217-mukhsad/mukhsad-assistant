plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.mukhsad.assistant"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mukhsad.assistant"
        minSdk = 26
        targetSdk = 34
        versionCode = 6
        versionName = "0.6"
        // The emulator test passes -PemulatorTest; phones only need the ARM libraries
        ndk {
            if (project.hasProperty("emulatorTest")) abiFilters += "x86_64"
            else abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }
    // One key for every build, so a new APK installs over the old one
    val keystore = file(System.getProperty("user.home") + "/mukhsad.keystore")
    if (keystore.exists()) {
        signingConfigs.getByName("debug") {
            storeFile = keystore
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    // "full" reads notifications; "lite" does not, in case the phone blocks "full"
    flavorDimensions += "edition"
    productFlavors {
        create("full") { dimension = "edition" }
        create("lite") { dimension = "edition" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    implementation("com.alphacephei:vosk-android:0.3.47") { isTransitive = false }
    testImplementation("junit:junit:4.13.2")
}
