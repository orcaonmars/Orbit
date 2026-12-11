import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

/** The device test for reading many photos in parts (androidTest/PhotoFlowInstrumentation.kt). */
val PHOTO_FLOW_RUNNER = "com.hydrogen.ai.PhotoFlowInstrumentation"
val photoFlowRequested = gradle.startParameter.taskNames.any { it.substringAfterLast(':') == "photoFlowDeviceTest" }

android {
    namespace = "com.hydrogen.ai"
    compileSdk = 35

    defaultConfig {
        // Permanent public ID of the released app. Never change it: phones treat a new ID as a different app,
        // so existing users would stop getting updates. Must match targetPackage in src/main/res/xml/shortcuts.xml.
        applicationId = "io.github.orcaonmars.orbit"
        minSdk = 26
        targetSdk = 35
        // Framework-only instrumentation avoids downloading test dependencies for offline QA. The photo flow task
        // below picks its own runner, so it needs no -P flag.
        testInstrumentationRunner = providers.gradleProperty("orbit.testRunner")
            .getOrElse(if (photoFlowRequested) PHOTO_FLOW_RUNNER else "com.hydrogen.ai.CredentialStoreInstrumentation")
        // Bump both together, then rewrite model/WhatsNew.kt so the next update shows its own notes.
        versionCode = 10
        versionName = "1.0.0-rc.1"
    }

    buildTypes {
        release {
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

/**
 * One command for the photo flow device test: `gradlew :app:photoFlowDeviceTest`. It installs the debug app and its
 * test APK, then runs the test against a keyless fake server on the device's loopback. It clears the debug app's data
 * first, so it refuses anything but an emulator. With more than one device connected, set ANDROID_SERIAL first.
 */
tasks.register("photoFlowDeviceTest") {
    group = "verification"
    description = "Runs the many-photos flow on a disposable emulator against a fake loopback server."
    dependsOn("installDebug", "installDebugAndroidTest")
    val adbFile = androidComponents.sdkComponents.adb
    doLast {
        val adb = adbFile.get().asFile.absolutePath
        fun run(vararg args: String): String {
            val process = ProcessBuilder(listOf(adb) + args).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            process.waitFor()
            return output
        }
        val emulator = run("shell", "getprop", "ro.kernel.qemu").trim() == "1" ||
            run("shell", "getprop", "ro.hardware").trim() in setOf("ranchu", "goldfish")
        check(emulator) {
            "photoFlowDeviceTest clears the debug app's data, so it only runs on an emulator. " +
                "Start one, or set ANDROID_SERIAL to an emulator's serial."
        }
        val runner = run("shell", "pm", "list", "instrumentation").lineSequence()
            .map { it.removePrefix("instrumentation:").substringBefore(" (").trim() }
            .firstOrNull { it.endsWith("/$PHOTO_FLOW_RUNNER") }
            ?: error("The photo flow runner isn't installed. Run the task again without -Porbit.testRunner.")
        run("shell", "pm", "clear", "com.hydrogen.ai")
        val output = run("shell", "am", "instrument", "-w", "-e", "disposableSynthetic", "true", runner)
        println(output)
        check("ORBIT_PHOTO_FLOW_PASS" in output) {
            "The photo flow test failed; see the output above. Screens and node dumps are in the debug app's files folder."
        }
    }
}
