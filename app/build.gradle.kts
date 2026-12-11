import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

// Optional release signing, used only when the maintainer asks for it on their own machine. The key file, alias and
// password never enter the repository: the path and alias come from environment variables or the user-level
// ~/.gradle/gradle.properties, and the password only from an environment variable. Without them, release builds stay
// unsigned, as CI and Build-Android.ps1 expect. See docs/BUILDING.md, "Signing a release".
val orbitSigningStore = providers.environmentVariable("ORBIT_SIGNING_STORE")
    .orElse(providers.gradleProperty("orbit.signing.store"))
val orbitSigningAlias = providers.environmentVariable("ORBIT_SIGNING_ALIAS")
    .orElse(providers.gradleProperty("orbit.signing.alias"))
val orbitSigningPassword = providers.environmentVariable("ORBIT_SIGNING_PASS")
val orbitSigningRequested = orbitSigningStore.isPresent || orbitSigningAlias.isPresent || orbitSigningPassword.isPresent
if (orbitSigningRequested && !(orbitSigningStore.isPresent && orbitSigningAlias.isPresent && orbitSigningPassword.isPresent)) {
    throw GradleException(
        "Release signing needs ORBIT_SIGNING_STORE, ORBIT_SIGNING_ALIAS and ORBIT_SIGNING_PASS together. " +
            "Set all three, or none for an unsigned release build."
    )
}

android {
    namespace = "com.hydrogen.ai"
    compileSdk = 36

    defaultConfig {
        // Permanent public ID of the released app. Never change it: phones treat a new ID as a different app,
        // so existing users would stop getting updates. Must match targetPackage in src/main/res/xml/shortcuts.xml.
        applicationId = "io.github.orcaonmars.orbit"
        minSdk = 26
        // Google Play has required target API 36 (Android 16) for new apps and updates since August 31, 2026.
        targetSdk = 36
        // Framework-only instrumentation avoids downloading test dependencies for offline QA.
        testInstrumentationRunner = providers.gradleProperty("orbit.testRunner")
            .getOrElse("com.hydrogen.ai.CredentialStoreInstrumentation")
        // Bump both together, then rewrite model/WhatsNew.kt so the next update shows its own notes.
        versionCode = 10
        versionName = "1.0.0-rc.1"
    }

    signingConfigs {
        if (orbitSigningRequested) {
            create("orbitRelease") {
                val store = file(orbitSigningStore.get())
                if (!store.isFile) throw GradleException("ORBIT_SIGNING_STORE does not point to a key file: $store")
                storeFile = store
                // New-OrbitSigningKey.ps1 makes a PKCS12 file, where the key and the file share one password.
                storeType = "pkcs12"
                storePassword = orbitSigningPassword.get()
                keyAlias = orbitSigningAlias.get()
                keyPassword = orbitSigningPassword.get()
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("orbitRelease")
            // R8 removes unused code and resources and optimizes the rest. Names are kept (proguard-rules.pro),
            // so a stack trace from a release build reads the same as the source.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        aidl = false
        buildConfig = true
        shaders = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Development (debug) builds keep the codename ID: the emulator QA scripts and test data use it, and a debug
// build can then sit next to the released app on the same phone. src/debug/res/xml/shortcuts.xml matches it.
androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        variant.applicationId.set("com.hydrogen.ai")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

composeCompiler {
    // The Compose mapping file only decodes renamed classes in release stack traces. Orbit keeps its names
    // (proguard-rules.pro), so the file adds nothing, and the tool that writes it is not in the offline build.
    includeComposeMappingFile.set(false)
}

dependencies {
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
