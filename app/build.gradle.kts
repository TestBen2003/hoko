plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Der Signaturschlüssel liegt bewusst nicht im Repo. Nur mit demselben Schlüssel lässt sich eine
// neue Version über die installierte App drüber installieren (siehe README).
val keystorePath: String? = System.getenv("HOKO_KEYSTORE")

android {
    namespace = "de.hoko.kalender"
    compileSdk = 36
    defaultConfig {
        applicationId = "de.hoko.kalender"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("hoko") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Die Tests des Kerns laufen am PC und auf echtem Android – Regex verhält sich dort anders.
    sourceSets["androidTest"].kotlin.srcDir("src/test/java/de/hoko/kalender/core")
    buildFeatures { compose = true }
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all { it.maxParallelForks = 2; it.maxHeapSize = "2g" }
    }
    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.01.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.work:work-runtime:2.11.2")
    implementation("org.dmfs:lib-recur:0.17.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation(platform("androidx.compose:compose-bom:2026.01.01"))
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("junit:junit:4.13.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
