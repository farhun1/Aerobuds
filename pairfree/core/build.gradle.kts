import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// What the app does that is not a screen and not Android: the brands (their specs and drivers), the connection, the equalizer's
// logic and the capture analysis. Plain Kotlin, which the desktop build (desktop/core) compiles from these very folders for
// Windows and macOS (docs/DESKTOP.md). Keep it free of android.*, androidx.* and java.* imports; what the system provides
// comes in through the interfaces `Transport`, `TextStore`, `PlatformInfo` and `ControlLink`.

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
        // Keeps out newer Java calls, which old Android versions do not have.
        freeCompilerArgs.add("-Xjdk-release=11")
    }
}

dependencies {
    api(project(":pairfree:protocol"))
    api(libs.coroutines.core)
    api(libs.kotlinx.io.core)
    api(libs.kotlinx.serialization.json)
    testImplementation(platform(libs.junit5.bom))
    testImplementation(libs.junit5.jupiter)
    testRuntimeOnly(libs.junit5.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    inputs.file(layout.projectDirectory.file("../data/samsung/reports/SM-R630_R630XXU0AXJ1.txt")).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("golden.dir", layout.projectDirectory.dir("src/test/resources/rows").asFile.absolutePath)
    systemProperty("golden.write", providers.gradleProperty("goldenWrite").orElse("").get())
}
