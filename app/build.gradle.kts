import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.nio.file.Files

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

/**
 * #174: the same patched versions as the root build script, for the tools Gradle resolves separately: Android lint and
 * the device-test platform. They run on the build machine only and never enter the APK.
 */
val patchedTooling = listOf(
    "com.google.guava:guava:33.7.2-jre",
    "org.apache.commons:commons-lang3:3.18.0",
    "org.apache.httpcomponents:httpclient:4.5.14",
    "org.bitbucket.b_c:jose4j:0.9.6",
    "org.bouncycastle:bcprov-jdk18on:1.86",
    "org.bouncycastle:bcpkix-jdk18on:1.86",
    "org.bouncycastle:bcutil-jdk18on:1.86",
    "org.jdom:jdom2:2.0.6.1"
)
configurations.matching { it.name == "androidLintTool" || it.name.contains("unified-test-platform") }.configureEach {
    patchedTooling.forEach { dependencyConstraints.add(project.dependencies.constraints.create(it)) }
}

/** The device test for reading many photos in parts (androidTest/PhotoFlowInstrumentation.kt). */
val PHOTO_FLOW_RUNNER = "com.hydrogen.ai.PhotoFlowInstrumentation"
val photoFlowRequested = gradle.startParameter.taskNames.any {
    it.substringAfterLast(':') in setOf("photoFlowDeviceTest", "photoCancelDeviceTest")
}
/** The device test for the FileProvider, key-hiding and PDF import fixes (androidTest/SecurityDeviceInstrumentation.kt). */
val SECURITY_RUNNER = "com.hydrogen.ai.SecurityDeviceInstrumentation"
val securityRequested = gradle.startParameter.taskNames.any { it.substringAfterLast(':') == "securityDeviceTest" }
/** The device test for PDF export (androidTest/PdfExportInstrumentation.kt). */
val PDF_EXPORT_RUNNER = "com.hydrogen.ai.PdfExportInstrumentation"
val pdfExportRequested = gradle.startParameter.taskNames.any { it.substringAfterLast(':') == "pdfExportDeviceTest" }
/** The device test for diagrams (androidTest/DiagramInstrumentation.kt). */
val DIAGRAM_RUNNER = "com.hydrogen.ai.DiagramInstrumentation"
val diagramRequested = gradle.startParameter.taskNames.any { it.substringAfterLast(':') == "diagramDeviceTest" }
/** The device test for interactive visuals (androidTest/VisualInstrumentation.kt). */
val VISUAL_RUNNER = "com.hydrogen.ai.VisualInstrumentation"
val visualRequested = gradle.startParameter.taskNames.any { it.substringAfterLast(':') == "visualDeviceTest" }
if (listOf(photoFlowRequested, securityRequested, pdfExportRequested, diagramRequested, visualRequested).count { it } > 1) {
    throw GradleException("Run the device tests one at a time: each installs its own test runner.")
}

// Optional release signing. The key file, alias and password never enter the repository: the path and alias come from
// environment variables or the user-level ~/.gradle/gradle.properties, and the password only from an environment
// variable. Without them, release builds stay unsigned, as CI expects. See docs/BUILDING.md, "Signing a release".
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
    buildToolsVersion = "36.0.0"

    defaultConfig {
        // Permanent public ID of the released app. Never change it: phones treat a new ID as a different app,
        // so existing users would stop getting updates. Must match targetPackage in src/main/res/xml/shortcuts.xml.
        applicationId = "io.github.orcaonmars.orbit"
        minSdk = 26
        targetSdk = 36
        // Framework-only instrumentation adds no test dependencies. The photo flow, security and PDF export tasks
        // below pick their own runner, so they need no -P flag.
        testInstrumentationRunner = providers.gradleProperty("orbit.testRunner").getOrElse(
            when {
                photoFlowRequested -> PHOTO_FLOW_RUNNER
                securityRequested -> SECURITY_RUNNER
                pdfExportRequested -> PDF_EXPORT_RUNNER
                diagramRequested -> DIAGRAM_RUNNER
                visualRequested -> VISUAL_RUNNER
                else -> "com.hydrogen.ai.CredentialStoreInstrumentation"
            }
        )
        // Bump both together, then rewrite model/WhatsNew.kt so the next update shows its own notes.
        versionCode = 14
        versionName = "1.2.0"
    }

    signingConfigs {
        if (orbitSigningRequested) {
            create("orbitRelease") {
                val store = file(orbitSigningStore.get())
                if (!store.isFile) throw GradleException("ORBIT_SIGNING_STORE does not point to a key file: $store")
                storeFile = store
                // scripts/New-OrbitSigningKey.ps1 makes a PKCS12 file, where the key and the file share one password.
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
            // Git details depend on how the source was fetched: a clone, a worktree and a source archive all differ.
            vcsInfo.include = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // JVM layout tests render the real Compose hierarchy without a phone or emulator.
    testOptions.unitTests.isIncludeAndroidResources = true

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
        // Libraries are packed exactly as published. Otherwise a machine with the NDK strips them and others don't.
        jniLibs.keepDebugSymbols += "**/*.so"
    }

    // The plugin can add a list of libraries to a signed APK, encrypted for one app store. Nobody else can read it,
    // and open-source app catalogs refuse an APK that has it.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

// Debug builds use the .debug suffix, so they install beside the released app and any older debug install
// without replacing it. src/debug/res/xml/shortcuts.xml and the QA tasks below use the same ID.
androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        variant.applicationId.set("io.github.orcaonmars.orbit.debug")
    }
}

// Only test artifacts include the synthetic desktop peer.
android.sourceSets.matching { it.name == "testDebug" || it.name == "androidTest" }.configureEach {
    kotlin.directories += "src/desktopTest/kotlin"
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

// Layout tests all target API 35. Resolve their runtime once through Gradle, not from inside each
// test worker. This keeps repository retries, the dependency cache and --offline effective.
val testLayoutSdk by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}
val testLayoutSdkDir = layout.buildDirectory.dir("testLayoutSdk")
val stageLayoutTestSdk by tasks.registering(Sync::class) {
    from(testLayoutSdk)
    into(testLayoutSdkDir)
}
tasks.withType<Test>().configureEach {
    if (name == "testDebugUnitTest") {
        inputs.files(stageLayoutTestSdk).withPathSensitivity(PathSensitivity.RELATIVE)
        val sdk = testLayoutSdkDir.get().asFile
        systemProperty("robolectric.dependency.dir", sdk.absolutePath)
        // Robolectric 4.18 opens the SDK's jar URL as a file name, leaving %20 in place of spaces.
        // Ask Windows for the same directory's short name after Sync has created it. The checkout
        // path is only the working directory and never part of the command.
        if (File.separatorChar == '\\' && ' ' in sdk.absolutePath) {
            doFirst {
                val cmd = File(System.getenv("SystemRoot"), "System32/cmd.exe")
                val query = ProcessBuilder(cmd.path, "/d", "/u", "/c", "for %I in (.) do @echo %~fsI")
                    .directory(sdk).start()
                val short = query.inputStream.bufferedReader(Charsets.UTF_16LE).use { it.readText().trim() }
                if (query.waitFor() == 0 && short.isNotEmpty() && Files.isSameFile(sdk.toPath(), File(short).toPath())) {
                    systemProperty("robolectric.dependency.dir", short)
                }
            }
        }
        // Draws the README, page and store pictures. scripts/capture_screens.py sets the folder; other runs leave it out.
        if (!providers.environmentVariable("ORBIT_CAPTURE_DIR").isPresent) exclude("**/DemoCaptures*")
    }
}

dependencies {
    implementation(project(":engine-llama"))
    implementation(project(":engine-whisper"))
    testLayoutSdk(libs.robolectricApi35)
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.webkit)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.noise)
    implementation(libs.okhttp)
    implementation(libs.zxing)
    implementation("com.google.mlkit:genai-prompt:1.0.0")

    implementation(libs.kotlinx.serialization.json)

    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.androidx.compose.ui.test)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.junit)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.kotlinx.coroutines.test)
}

/**
 * The device tests share one body. The many-photos tests differ by scenario (androidTest/PhotoFlowInstrumentation.kt):
 * - `photoFlowDeviceTest`: read all 40 photos, stop once, retry, get the answer (ORBIT_PHOTO_FLOW_PASS).
 * - `photoCancelDeviceTest`: stop during part 1 and leave it; nothing else is read or answered (ORBIT_PHOTO_CANCEL_PASS).
 * Each installs the debug app and its test APK, then runs against a keyless fake server on the device's loopback. Both
 * clear the debug app's data first, so they refuse anything but an emulator. With more than one device connected, set
 * ANDROID_SERIAL first.
 */
fun registerDeviceTask(name: String, runnerClass: String, passMarker: String, what: String, scenario: String? = null) {
    tasks.register(name) {
        group = "verification"
        description = what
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
                "$name clears the debug app's data, so it only runs on an emulator. " +
                    "Start one, or set ANDROID_SERIAL to an emulator's serial."
            }
            val runner = run("shell", "pm", "list", "instrumentation").lineSequence()
                .map { it.removePrefix("instrumentation:").substringBefore(" (").trim() }
                .firstOrNull { it.endsWith("/$runnerClass") }
                ?: error("The runner $runnerClass isn't installed. Run the task again without -Porbit.testRunner.")
            run("shell", "pm", "clear", "io.github.orcaonmars.orbit.debug")
            val args = buildList {
                addAll(listOf("-e", "disposableSynthetic", "true"))
                if (scenario != null) addAll(listOf("-e", "scenario", scenario))
            }
            val output = run("shell", "am", "instrument", "-w", *args.toTypedArray(), runner)
            println(output)
            check(passMarker in output) {
                "$name failed; see the output above. Screens and node dumps are in the debug app's files folder."
            }
        }
    }
}

registerDeviceTask(
    name = "photoFlowDeviceTest",
    runnerClass = PHOTO_FLOW_RUNNER,
    scenario = "retry",
    passMarker = "ORBIT_PHOTO_FLOW_PASS",
    what = "Runs the many-photos flow on a disposable emulator against a fake loopback server."
)
registerDeviceTask(
    name = "photoCancelDeviceTest",
    runnerClass = PHOTO_FLOW_RUNNER,
    scenario = "cancel",
    passMarker = "ORBIT_PHOTO_CANCEL_PASS",
    what = "Stops the 40-photo read during part 1 and checks nothing else is read or answered."
)
registerDeviceTask(
    name = "pdfExportDeviceTest",
    runnerClass = PDF_EXPORT_RUNNER,
    passMarker = "ORBIT_PDF_EXPORT_PASS",
    what = "Makes PDF, Word, PowerPoint and Excel files with formulas, drawings, code and tables in the real WebView, on a disposable emulator."
)

registerDeviceTask(
    name = "diagramDeviceTest",
    runnerClass = DIAGRAM_RUNNER,
    passMarker = "ORBIT_DIAGRAM_PASS",
    what = "Draws diagrams in the real WebView and checks that nothing leaves it, on a disposable emulator."
)

registerDeviceTask(
    name = "visualDeviceTest",
    runnerClass = VISUAL_RUNNER,
    passMarker = "ORBIT_VISUAL_PASS",
    what = "Runs interactive visuals in the real WebView and checks that nothing leaves them, on a disposable emulator."
)

/**
 * One command for the security device test: `gradlew :app:securityDeviceTest`. It installs the debug app and its test
 * APK, then checks the FileProvider, key-hiding and PDF import fixes with fake keys and a fake server on the device's
 * loopback. It clears the debug app's data first, so it refuses anything but an emulator. With more than one device
 * connected, set ANDROID_SERIAL first.
 */
tasks.register("securityDeviceTest") {
    group = "verification"
    description = "Checks the FileProvider, key-hiding and PDF import fixes on a disposable emulator."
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
            "securityDeviceTest clears the debug app's data, so it only runs on an emulator. " +
                "Start one, or set ANDROID_SERIAL to an emulator's serial."
        }
        val runner = run("shell", "pm", "list", "instrumentation").lineSequence()
            .map { it.removePrefix("instrumentation:").substringBefore(" (").trim() }
            .firstOrNull { it.endsWith("/$SECURITY_RUNNER") }
            ?: error("The security test runner isn't installed. Run the task again without -Porbit.testRunner.")
        run("shell", "pm", "clear", "io.github.orcaonmars.orbit.debug")
        val output = run("shell", "am", "instrument", "-w", "-e", "disposableSynthetic", "true", runner)
        println(output)
        check("ORBIT_SECURITY_DEVICE_PASS" in output) {
            "The security device test failed; see the output above. The receipt (security-device.json) and, for a " +
                "failed check, a screenshot and node dump are in the debug app's files folder."
        }
    }
}
