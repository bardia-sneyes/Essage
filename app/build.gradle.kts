plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "com.essage.app"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.essage"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        // CI passes its run number so every downloaded build installs over the previous one.
        versionCode = providers.environmentVariable("ESSAGE_VERSION_CODE").orNull?.toInt() ?: 1
        versionName = "0.0.1"
    }

    signingConfigs {
        // Shared debug key so builds from CI and from any laptop update each other in place.
        // Debug only: release signing will use a key that never lives in the repo.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-dev"
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        // Robolectric screenshot tests (src/test/.../screenshots) need the merged resources and fonts.
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            // Robolectric Native Graphics: real Skia rendering on the JVM.
            test.systemProperty("robolectric.graphicsMode", "NATIVE")
            test.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            test.maxHeapSize = "3g"
            // Robolectric's SDK 36 sandbox reaches into FileDescriptor internals.
            test.jvmArgs("--add-opens=java.base/jdk.internal.access=ALL-UNNAMED")
        }
    }
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:otp"))
    implementation(project(":core:telephony"))
    implementation(project(":core:data"))
    implementation(project(":core:intelligence"))
    implementation(project(":core:agents"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.coil.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)
    // Hosts composables in the Robolectric screenshot tests (debug variant only; unit tests read its manifest).
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
}
