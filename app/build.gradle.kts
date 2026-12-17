plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Firebase is optional: drop your google-services.json into app/ to enable real
// accounts and live sharing. Without it the app runs in offline Demo mode.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

// Fixed signing key so every APK installs over the previous one.
// Default: the public repo key in signing/repo-signing.jks (personal use, sideload only).
// Optional override: SIGNING_STORE_FILE, SIGNING_STORE_PASSWORD, SIGNING_KEY_ALIAS, SIGNING_KEY_PASSWORD.
val envStoreFile = System.getenv("SIGNING_STORE_FILE")?.let { file(it) }?.takeIf { it.exists() }
val signingStoreFile = envStoreFile ?: rootProject.file("signing/repo-signing.jks").takeIf { it.exists() }

android {
    namespace = "com.gundil.lifetracking"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.gundil.lifetracking"
        minSdk = 26
        targetSdk = 35
        versionCode = 51
        versionName = "1.0.0-alpha.51"
    }

    signingConfigs {
        if (signingStoreFile != null) {
            create("fixed") {
                storeFile = signingStoreFile
                storePassword = if (envStoreFile != null) System.getenv("SIGNING_STORE_PASSWORD") else "gundil-public"
                keyAlias = if (envStoreFile != null) System.getenv("SIGNING_KEY_ALIAS") else "gundil"
                keyPassword = if (envStoreFile != null) System.getenv("SIGNING_KEY_PASSWORD") else "gundil-public"
            }
        }
    }

    buildTypes {
        if (signingStoreFile != null) {
            getByName("debug") { signingConfig = signingConfigs.getByName("fixed") }
        }
        release {
            if (signingStoreFile != null) signingConfig = signingConfigs.getByName("fixed")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            // Optional: -ProbolectricRepo=<maven url> when Maven Central rate-limits downloads.
            // The JVM HTTP client has no PATCH; PbClient sets it by reflection in JVM tests only.
            all { it.jvmArgs("--add-opens", "java.base/java.net=ALL-UNNAMED") }
            (project.findProperty("robolectricRepo") as String?)?.let { repo ->
                all { it.systemProperty("robolectric.dependency.repo.url", repo) }
            }
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.play.services.location)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.messaging)
    implementation(libs.osmdroid)
    implementation(libs.okhttp)
    implementation(libs.androidx.car.app)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.test.manifest)
}
