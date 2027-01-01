plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "ec.gob.cnel.medidores"
    compileSdk = 35

    defaultConfig {
        applicationId = "ec.gob.cnel.medidores"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "0.3.0-fase1-3"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
        }
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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

    testOptions {
        unitTests.all {
            it.useJUnitPlatform()
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    // Offline vector maps
    implementation("com.github.mapsforge.mapsforge:mapsforge-map-android:0.22.0")
    implementation("com.github.mapsforge.mapsforge:mapsforge-map:0.22.0")
    implementation("com.github.mapsforge.mapsforge:mapsforge-themes:0.22.0")

    // MapLibre Native: motor GPU experimental independiente del mapa Mapsforge.\n    implementation("org.maplibre.gl:android-sdk:13.8.0")\n\n    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // USB-serial (Sección 4)
    implementation("com.github.mik3y:usb-serial-for-android:3.8.1")

    // Room persistence (Sección 4)
    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // JUnit 5 (Sección 5)
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
