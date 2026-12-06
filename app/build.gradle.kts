import org.gradle.internal.os.OperatingSystem
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val cargo = File(System.getProperty("user.home"), ".cargo/bin/cargo").absolutePath
val coreDir = rootProject.file("core")
val jniLibsDir = layout.buildDirectory.dir("rustJniLibs").get().asFile
val uniFfiOut = layout.buildDirectory.dir("generated/uniffi").get().asFile

android {
    namespace = "app.merona.photo"
    compileSdk = 36
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "app.merona.photo"
        minSdk = 29
        targetSdk = 36
        versionCode = 59
        versionName = "0.9.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    sourceSets["main"].jniLibs.srcDir(jniLibsDir)
    sourceSets["main"].kotlin.srcDir(layout.buildDirectory.dir("generated/uniffi").get().asFile)

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

signingConfigs {
        create("release") {
            // Keystore lives outside the repo; ship without it and the build
            // falls back to no signing rather than shipping a broken APK.
            val propsFile = File(System.getProperty("user.home"), ".merona/keystore.properties")
            if (propsFile.exists()) {
                val props = Properties().apply { propsFile.inputStream().use { load(it) } }
                storeFile = File(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // R8 stays off: UniFFI's generated bindings and JNA's reflective
            // loading are exactly what shrinking breaks, and the APK is small
            // enough without taking that risk.
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

val buildRustHost = tasks.register<Exec>("buildRustHost") {
    group = "rust"
    description = "Debug build of merona-core for the host, used by bindgen."
    workingDir = coreDir
    commandLine(cargo, "build")
}

val generateUniffiBindings = tasks.register<Exec>("generateUniffiBindings") {
    group = "rust"
    description = "Generate Kotlin bindings from the compiled Rust library."
    dependsOn(buildRustHost)
    workingDir = coreDir
    val hostLib = when {
        OperatingSystem.current().isLinux -> "target/debug/libmerona_core.so"
        OperatingSystem.current().isMacOsX -> "target/debug/libmerona_core.dylib"
        else -> "target/debug/merona_core.dll"
    }
    doFirst { uniFfiOut.deleteRecursively() }
    commandLine(
        cargo,
        "run", "-q", "--bin", "uniffi-bindgen", "--",
        "generate", "--library", hostLib,
        "--language", "kotlin",
        "--out-dir", uniFfiOut.absolutePath,
        "--no-format",
    )
    inputs.dir(coreDir.resolve("src"))
    inputs.file(coreDir.resolve("Cargo.toml"))
    outputs.dir(uniFfiOut)
}

val buildRustAndroid = tasks.register<Exec>("buildRustAndroid") {
    group = "rust"
    description = "Cross-compile merona-core for arm64-v8a and x86_64."
    workingDir = coreDir
    commandLine(
        cargo,
        "ndk",
        "-t", "arm64-v8a",
        "-t", "x86_64",
        "-o", jniLibsDir.absolutePath,
        "build", "--release",
    )
    inputs.dir(coreDir.resolve("src"))
    inputs.file(coreDir.resolve("Cargo.toml"))
    outputs.dir(jniLibsDir)
}

tasks.named("preBuild") {
    dependsOn(generateUniffiBindings, buildRustAndroid)
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("net.java.dev.jna:jna:5.19.1@aar")

    // On-device inpainting. Models are downloaded at runtime, not bundled.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
}