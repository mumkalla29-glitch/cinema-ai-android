plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.cinemaai.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.cinemaai.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 15
        versionName = "13.0.0-beta1"

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    val keystorePath = System.getenv("CINEMA_KEYSTORE_PATH")
    val keystorePass = System.getenv("CINEMA_KEYSTORE_PASSWORD")
    val keyAliasVal = System.getenv("CINEMA_KEY_ALIAS")
    val keyPassVal = System.getenv("CINEMA_KEY_PASSWORD")
    val hasPersistentKeystore = !keystorePath.isNullOrBlank() &&
        !keystorePass.isNullOrBlank() &&
        !keyAliasVal.isNullOrBlank() &&
        !keyPassVal.isNullOrBlank() &&
        file(keystorePath).exists()

    signingConfigs {
        if (hasPersistentKeystore) {
            create("persistent") {
                storeFile = file(keystorePath!!)
                storePassword = keystorePass
                keyAlias = keyAliasVal
                keyPassword = keyPassVal
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasPersistentKeystore) {
                signingConfig = signingConfigs.getByName("persistent")
            }
        }
        debug {
            applicationIdSuffix = ""
            isDebuggable = true
            if (hasPersistentKeystore) {
                signingConfig = signingConfigs.getByName("persistent")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation("org.opencv:opencv:4.11.0")
    val composeBom = platform("androidx.compose:compose-bom:2024.09.02")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // On-device Hardware-Accelerated Video Editing & Playback (Media3)
    val media3Version = "1.4.1"
    implementation("androidx.media3:media3-transformer:$media3Version")
    implementation("androidx.media3:media3-effect:$media3Version")
    implementation("androidx.media3:media3-common:$media3Version")
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-ui:$media3Version")

    // Optional Gemini Multimodal REST API client (strictly opt-in only)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Encrypted on-device storage for optional Gemini API key
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // Smooth local thumbnail rendering
    implementation("io.coil-kt:coil-compose:2.7.0")
}
