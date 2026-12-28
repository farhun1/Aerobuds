import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { alias(libs.plugins.kotlin.jvm) }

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
    // The brands taken from PairFree; `api` because the app gives them its Bluetooth (Transport).
    api(project(":pairfree:core"))
    testImplementation(libs.junit)
}
