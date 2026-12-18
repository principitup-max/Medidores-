plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "ec.gob.cnel.medidores.prologa"
    compileSdk = 35
    defaultConfig {
        applicationId = "ec.gob.cnel.medidores.prologa"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "0.3.0-integrado-rf"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.github.mik3y:usb-serial-for-android:3.8.1")
}
