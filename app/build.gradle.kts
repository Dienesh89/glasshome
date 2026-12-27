plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "mg"
    compileSdk = 35
    defaultConfig { applicationId = "com.glassmoto.home"; minSdk = 33; targetSdk = 35; versionCode = 1; versionName = "1.0" }
    signingConfigs { getByName("debug") { storeFile = file("debug.jks"); storePassword = "android"; keyAlias = "a"; keyPassword = "android" } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
