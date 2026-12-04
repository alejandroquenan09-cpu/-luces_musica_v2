plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.luces.musica"
    compileSdk = 34
    defaultConfig { applicationId = "com.luces.musica"; minSdk = 29; targetSdk = 34; versionCode = 4; versionName = "2.2" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation("androidx.palette:palette:1.0.0") }
