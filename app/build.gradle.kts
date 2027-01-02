plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.vaishnav.safenet"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.vaishnav.safenet"
        minSdk = 26
        targetSdk = 36
        versionCode = 28
        versionName = "3.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
        // Size: ship arm64-v8a native libs only (MapLibre ships 4 ABIs;
        // arm64 covers virtually all phones since ~2019 incl. Mi/HyperOS).
        // This is the single biggest APK cut (58MB -> ~20MB range).
        ndk { abiFilters += "arm64-v8a" }
        // Size: library locales trimmed to the languages SafeNet ships.
        resourceConfigurations += listOf("en", "hi")
    }
    // Permanent SafeNet signing: GitHub Actions decodes the keystore from
    // secrets and passes these env vars, so every APK has the SAME signature
    // and updates install over the old app (data stays). Without the env vars
    // (local Android Studio build) it falls back to the normal debug key.
    // Never commit the keystore or passwords to the repo.
    // NOTE: the keystore is PKCS12 (despite the .jks name), so the key
    // password must be identical to the store password. Using a different
    // SAFENET_KEY_PASSWORD fails packageDebug with a KeytoolException
    // ("Given final block not properly padded"), so keyPassword reuses
    // SAFENET_KEYSTORE_PASSWORD and no separate key password is required.
    val safenetKeystorePath = System.getenv("SAFENET_KEYSTORE_PATH")
    val hasSafenetSigning = !safenetKeystorePath.isNullOrBlank() &&
        file(safenetKeystorePath).exists() &&
        !System.getenv("SAFENET_KEYSTORE_PASSWORD").isNullOrBlank() &&
        !System.getenv("SAFENET_KEY_ALIAS").isNullOrBlank()
    signingConfigs {
        if (hasSafenetSigning) {
            create("safenet") {
                storeFile = file(safenetKeystorePath!!)
                storePassword = System.getenv("SAFENET_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SAFENET_KEY_ALIAS")
                keyPassword = System.getenv("SAFENET_KEYSTORE_PASSWORD")
                // Maximum installer compatibility: sign with v1+v2+v3.
                // v2-only APKs can show generic "App not installed" on some
                // OEM installers / older Android versions.
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }
    buildTypes {
        debug {
            // CI ships assembleDebug as the installable APK, so the size
            // optimizations must apply here too: R8 minify + resource
            // shrinking (strips unused Compose icons/library code).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasSafenetSigning) {
                signingConfig = signingConfigs.getByName("safenet")
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasSafenetSigning) {
                signingConfig = signingConfigs.getByName("safenet")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.09.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // MapLibre (open source, no key/billing) + OpenFreeMap style.
    // OpenGL variant for widest phone compatibility (incl. Mi).
    implementation("org.maplibre.gl:android-sdk-opengl:13.8.0")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    testImplementation("junit:junit:4.13.2")
}
