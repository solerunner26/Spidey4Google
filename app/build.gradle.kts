plugins { id("com.android.application") }
android {
    namespace = "studio.verticalrescue"
    compileSdk = 36
    defaultConfig {
        applicationId = "studio.verticalrescue"
        minSdk = 35
        targetSdk = 36
        versionCode = 2
        versionName = "1.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
