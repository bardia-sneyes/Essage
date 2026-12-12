import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.roborazzi)
}

// Every APK build gets a higher versionCode than the one before, so it always installs over the last.
// The next number lives in version.properties (committed); each assemble/install task uses it and then raises it.
// ESSAGE_VERSION_CODE overrides it (CI passes its run number) and then the file is left alone.
val versionPropertiesFile = rootProject.layout.projectDirectory.file("version.properties")
val versionCodeOverride = providers.environmentVariable("ESSAGE_VERSION_CODE").orNull?.toInt()
val nextVersionCode = providers.fileContents(versionPropertiesFile).asText.map { text ->
    Properties().apply { load(text.reader()) }.getProperty("versionCode").trim().toInt()
}

// Only locals are captured below, so the configuration cache can store the task.
val bumpVersionCode = tasks.register("bumpVersionCode") {
    val file = versionPropertiesFile.asFile
    val built = nextVersionCode
    val overridden = versionCodeOverride != null
    onlyIf("ESSAGE_VERSION_CODE is not set") { !overridden }
    outputs.upToDateWhen { false }
    doLast {
        val next = built.get() + 1
        file.writeText(file.readText().replace(Regex("""(?m)^versionCode=.*$"""), "versionCode=$next"))
        logger.lifecycle("Built versionCode ${built.get()}; next APK build gets $next")
    }
}

tasks.matching { it.name.matches(Regex("(assemble|install)(Debug|Preview|Release)")) }.configureEach {
    finalizedBy(bumpVersionCode)
}

// Release signing comes from outside the repo: Gradle properties (for example in ~/.gradle/gradle.properties)
// or environment variables, for CI. Without them, assembleRelease still builds, unsigned.
//   essage.release.storeFile      ESSAGE_RELEASE_STORE_FILE
//   essage.release.storePassword  ESSAGE_RELEASE_STORE_PASSWORD
//   essage.release.keyAlias       ESSAGE_RELEASE_KEY_ALIAS
//   essage.release.keyPassword    ESSAGE_RELEASE_KEY_PASSWORD
fun releaseSigning(name: String): String? =
    providers.gradleProperty("essage.release.$name")
        .orElse(providers.environmentVariable("ESSAGE_RELEASE_" + name.replace(Regex("([A-Z])"), "_$1").uppercase()))
        .orNull
        ?.takeIf { it.isNotBlank() }

val releaseStoreFile = releaseSigning("storeFile")

composeCompiler {
    // Marks the immutable models of the non-Compose core modules as stable (see the file).
    stabilityConfigurationFiles.add(rootProject.layout.projectDirectory.file("compose-stability.conf"))
}

// Opt-in Compose compiler reports: ./gradlew -PcomposeReports :app:compileDebugKotlin
// writes app/build/compose-reports (skippability of every composable and stability of every class).
if (providers.gradleProperty("composeReports").isPresent) {
    composeCompiler {
        reportsDestination.set(layout.buildDirectory.dir("compose-reports"))
        metricsDestination.set(layout.buildDirectory.dir("compose-reports"))
    }
}

android {
    namespace = "com.essage.app"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.essage"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = versionCodeOverride ?: nextVersionCode.get()
        versionName = "0.0.2"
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
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = releaseSigning("storePassword")
                keyAlias = releaseSigning("keyAlias")
                keyPassword = releaseSigning("keyPassword")
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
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
            if (releaseStoreFile != null) signingConfig = signingConfigs.getByName("release")
        }
        // A release build (R8, not debuggable, baseline profile) that installs over the debug app:
        // same package and key, so it is how the app should be judged for speed on a phone.
        // Debuggable builds run Compose several times slower.
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-preview"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    // Both install as com.essage.debug, and a home screen shortcut has to name the package it opens.
    for (name in listOf("debug", "preview")) sourceSets.getByName(name).res.srcDir("src/suffixed/res")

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
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    // Installs the baseline profile (ours and the libraries') on sideloaded builds too; Compose
    // brings it in already, this keeps it if that ever changes.
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.coil.compose)
    // The home screen widget (Apache 2.0).
    implementation(libs.androidx.glance.appwidget)
    // Glance pulls in WorkManager 2.7.1, which crashes at app start on Android 14 and later
    // (it starts with the app); a current WorkManager replaces it.
    implementation(libs.androidx.work.runtime)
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
