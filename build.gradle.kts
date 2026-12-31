// Top-level build file where you can add configuration options common to all sub-projects/modules.

// #174: patched versions for libraries that the Android and Kotlin plugins bring into the build itself. Constraints
// only raise a version, and none of these reach the app: releaseRuntimeClasspath is unchanged.
buildscript {
    dependencies {
        constraints {
            listOf(
                "com.google.guava:guava:33.7.2-jre",
                "org.apache.commons:commons-lang3:3.18.0",
                "org.apache.httpcomponents:httpclient:4.5.14",
                "org.bitbucket.b_c:jose4j:0.9.6",
                "org.bouncycastle:bcprov-jdk18on:1.86",
                "org.bouncycastle:bcpkix-jdk18on:1.86",
                "org.bouncycastle:bcutil-jdk18on:1.86",
                "org.jdom:jdom2:2.0.6.1"
            ).forEach { classpath(it) }
        }
    }
}

plugins {
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
