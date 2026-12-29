import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Signed release (v2.0): agar project root mein keystore.properties hai aur
// uski keystore file maujood hai, to release APK usi key se sign hoga.
// Warna (file na ho / adhuri ho) release build debug key se sign hoga taaki
// build fail na ho — debug-signed APK sirf team testing ke liye hai,
// Play Store / final distribution ke liye nahi.
// keystore.properties aur *.keystore kabhi GitHub/zip mein mat bhejo (README dekho).
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties()
if (keystorePropsFile.exists()) {
    keystorePropsFile.inputStream().use { keystoreProps.load(it) }
}
val releaseStorePath = keystoreProps.getProperty("storeFile", "")?.trim().orEmpty()
val releaseStoreFile: File? = when {
    releaseStorePath.isEmpty() -> null
    File(releaseStorePath).isAbsolute -> File(releaseStorePath)
    else -> rootProject.file(releaseStorePath)
}
val hasReleaseSigning = keystorePropsFile.exists() &&
    releaseStoreFile?.exists() == true &&
    !keystoreProps.getProperty("storePassword").isNullOrBlank() &&
    !keystoreProps.getProperty("keyAlias").isNullOrBlank() &&
    !keystoreProps.getProperty("keyPassword").isNullOrBlank()

android {
    namespace = "com.bgscholar.admin"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.bgscholar.admin"
        minSdk = 24
        targetSdk = 34
        versionCode = 13
        versionName = "2.2"
    }
    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // keystore.properties ho to signed release, warna debug signing.
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}
dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.google.zxing:core:3.5.3")
}
