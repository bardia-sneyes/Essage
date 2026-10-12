plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.essage.core.data"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        // Robolectric (backup format tests) needs the merged manifest and resources.
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    // api: Conversation and OutgoingAttachment appear in this module's public signatures.
    api(project(":core:telephony"))
    implementation(project(":core:mms"))
    // api: SpamFilter and SenderPattern appear in SpamLists' public signatures.
    api(project(":core:intelligence"))
    // api: SenderOtpRule appears in OtpSenderRules' public signatures.
    api(project(":core:otp"))
    api(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
}
