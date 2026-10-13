plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.essage.core.agents"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        // Robolectric (the SQLite store tests) needs the merged manifest and resources.
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    api(libs.kotlinx.coroutines.android)
    // SSH to the user's own computer over Tailscale: sign in, set agents up, tunnel to them (Apache 2.0).
    implementation(libs.sshj)
    // sshj's crypto (Ed25519 keys, curve25519 key exchange); MIT-style Bouncy Castle licence.
    implementation(libs.bouncycastle.prov)
    implementation(libs.bouncycastle.pkix)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
}
