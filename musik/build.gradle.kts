plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Gleicher Schlüssel wie beim Kalender, siehe README.
val keystorePath: String? = System.getenv("HOKO_KEYSTORE")

android {
    namespace = "de.hoko.musik"
    compileSdk = 36
    defaultConfig {
        applicationId = "de.hoko.musik"
        minSdk = 31
        targetSdk = 36
        versionCode = 2
        versionName = "1.1"
    }
    signingConfigs {
        if (keystorePath != null) create("hoko") {
            storeFile = file(keystorePath)
            storePassword = System.getenv("HOKO_KEYSTORE_PASSWORD")
            keyAlias = "hoko"
            keyPassword = System.getenv("HOKO_KEYSTORE_PASSWORD")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("hoko") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions.unitTests.isIncludeAndroidResources = true
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation("androidx.media:media:1.7.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
}
