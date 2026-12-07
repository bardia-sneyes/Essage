plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core:otp"))
    testImplementation(libs.junit)
}

/*
 * Rebuilds the ad/purpose model shipped in src/main/resources (see training/README.md).
 * Manual only: ./gradlew :core:intelligence:trainPurposeModel -PtrainArgs="--data training/seed.tsv --eval"
 */
tasks.register<JavaExec>("trainPurposeModel") {
    group = "training"
    description = "Trains the message purpose model; pass arguments with -PtrainArgs=\"...\"."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.essage.core.intelligence.training.PurposeTrainerKt")
    workingDir = projectDir
    args((project.findProperty("trainArgs") as String? ?: "--data training/seed.tsv --eval").split(" ").filter { it.isNotBlank() })
}
