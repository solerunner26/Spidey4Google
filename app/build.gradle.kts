plugins { id("com.android.application") }
android {
    namespace = "studio.verticalrescue"
    compileSdk = 37
    defaultConfig {
        applicationId = "studio.verticalrescue"
        minSdk = 36
        targetSdk = 37
        versionCode = 3
        versionName = "2.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
