plugins {
    id("com.android.application")
}

android {
    namespace = "studio.verticalrescue"
    compileSdk = 36
    defaultConfig {
        applicationId = "studio.verticalrescue"
        minSdk = 34
        targetSdk = 36
        versionCode = 4
        versionName = "3.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        abortOnError = true
        checkReleaseBuilds = false
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
