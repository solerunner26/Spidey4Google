import java.util.Properties

plugins {
    id("com.android.application")
}

val versionProps = Properties().apply {
    val f = rootProject.file("version.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val verMajor = versionProps.getProperty("VERSION_MAJOR", "3").toInt()
val verMinor = versionProps.getProperty("VERSION_MINOR", "1").toInt()
val verPatch = versionProps.getProperty("VERSION_PATCH", "0").toInt()
val verName = "$verMajor.$verMinor.$verPatch"
val verCode = verMajor * 10000 + verMinor * 100 + verPatch

val releaseKeystoreFile = rootProject.file(System.getenv("SIGNING_STORE_FILE") ?: "keystore/release.keystore")

android {
    namespace = "studio.verticalrescue"
    compileSdk = 37

    defaultConfig {
        applicationId = "studio.verticalrescue"
        minSdk = 34
        targetSdk = 37
        versionCode = verCode
        versionName = verName
    }

    signingConfigs {
        create("release") {
            if (releaseKeystoreFile.exists()) {
                storeFile = releaseKeystoreFile
                storePassword = System.getenv("SIGNING_STORE_PASSWORD") ?: "android"
                keyAlias = System.getenv("SIGNING_KEY_ALIAS") ?: "androiddebugkey"
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD") ?: "android"
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (releaseKeystoreFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        getByName("release") {
            isMinifyEnabled = false
            isShrinkResources = false
            if (releaseKeystoreFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
