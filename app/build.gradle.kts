plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.example.spatialpaperplane"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.spatialpaperplane"
        minSdk = 35
        targetSdk = 35
        versionCode = 1
        versionName = "V1.0.0"
        ndk { abiFilters.add("arm64-v8a") }
    }

    flavorDimensions += "scanAccess"
    productFlavors {
        create("standard") {
            dimension = "scanAccess"
            buildConfigField("boolean", "ROOM_SCAN_ENABLED", "false")
        }
        create("internalScan") {
            dimension = "scanAccess"
            buildConfigField("boolean", "ROOM_SCAN_ENABLED", "true")
        }
    }

    androidResources { noCompress += listOf("bundle", "usdz", "glb", "ktx") }
    buildTypes {
        getByName("debug") { isMinifyEnabled = false }
        release {
            // Competition demo: installable development signature; no private key enters the repository.
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions { jvmTarget = "11" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.spatial.bom))
    implementation(libs.spatial.core)
    implementation(libs.spatial.foundation)
    implementation(libs.spatial.ui.platform)
    implementation(libs.spatial.ui.foundation)
    implementation(libs.spatial.ui.design)
    implementation(libs.spatial.ui.sense)
    implementation(libs.spatial.ui.tracking)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appcompat)
    "internalScanImplementation"(libs.spatial.ml.securemr)
    "internalScanImplementation"(libs.spatial.ml.readback)
}

configurations.all {
    resolutionStrategy {
        exclude("androidx.compose.ui", "ui")
        exclude("androidx.compose.ui", "ui-graphics")
        exclude("androidx.compose.ui", "ui-text")
        exclude("androidx.compose.foundation", "foundation")
    }
}
