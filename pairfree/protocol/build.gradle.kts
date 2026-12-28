import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The protocol core: frames, reassembly, EQ encoding, and the command and model tables.
// No Android dependencies, so iOS can reuse it. Keep src/main free of java.* imports
// so this can become a Kotlin Multiplatform module without rewriting it.

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    explicitApi()
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
        // Keeps out newer Java calls, which old Android versions do not have.
        freeCompilerArgs.add("-Xjdk-release=11")
    }
}

// The generate*Tables tasks: Kotlin constants and tables written from data/<brand>/*.json, so no number is retyped.
apply(from = "tables.gradle.kts")

val dataDir: Directory = layout.projectDirectory.dir("../data/soundpeats")

kotlin.sourceSets.main {
    kotlin.srcDir(tasks.named("generateYandexTables"))
    kotlin.srcDir(tasks.named("generateBeyerdynamicTables"))
    kotlin.srcDir(tasks.named("generateTeufelTables"))
    kotlin.srcDir(tasks.named("generateMotorolaTables"))
    kotlin.srcDir(tasks.named("generateKzTables"))
    kotlin.srcDir(tasks.named("generateTozoTables"))
    kotlin.srcDir(tasks.named("generateWalkersTables"))
    kotlin.srcDir(tasks.named("generateEposTables"))
    kotlin.srcDir(tasks.named("generateBoatTables"))
    kotlin.srcDir(tasks.named("generateGoboultTables"))
    kotlin.srcDir(tasks.named("generateHocoProductTables"))
    kotlin.srcDir(tasks.named("generateHocoTables"))
    kotlin.srcDir(tasks.named("generateLenovoTables"))
    kotlin.srcDir(tasks.named("generateShokzTables"))
    kotlin.srcDir(tasks.named("generatePhilipsTables"))
    kotlin.srcDir(tasks.named("generateUgreenTables"))
    kotlin.srcDir(tasks.named("generateVivoTables"))
    kotlin.srcDir(tasks.named("generateDenonTables"))
    kotlin.srcDir(tasks.named("generateDellModels"))
    kotlin.srcDir(tasks.named("generateTechnicsModels"))
    kotlin.srcDir(tasks.named("generateDellCommandTables"))
    kotlin.srcDir(tasks.named("generateFairbudsCommandTables"))
    kotlin.srcDir(tasks.named("generateHuaweiTables"))
    kotlin.srcDir(tasks.named("generateBaseusTables"))
    kotlin.srcDir(tasks.named("generateCambridgeTables"))
    kotlin.srcDir(tasks.named("generateSennheiserTables"))
    kotlin.srcDir(tasks.named("generateMoondropTables"))
    kotlin.srcDir(tasks.named("generateJabraTables"))
    kotlin.srcDir(tasks.named("generateSkullcandyTables"))
    kotlin.srcDir(tasks.named("generateSkullcandyModels"))
    kotlin.srcDir(tasks.named("generateIdentifyTables"))
    kotlin.srcDir(tasks.named("generateEarfunTables"))
    kotlin.srcDir(tasks.named("generateTables"))
    kotlin.srcDir(tasks.named("generatePixelTables"))
    kotlin.srcDir(tasks.named("generateQcyTables"))
    kotlin.srcDir(tasks.named("generateOneMoreTables"))
    kotlin.srcDir(tasks.named("generateSamsungTables"))
    kotlin.srcDir(tasks.named("generateSonyTables"))
    kotlin.srcDir(tasks.named("generateBoseTables"))
    kotlin.srcDir(tasks.named("generateJblTables"))
}

dependencies {
    // The one conversation loop every brand shares (Conversation.kt) is coroutines; the library is multiplatform, as this module must stay.
    api(libs.coroutines.core)
    testImplementation(libs.coroutines.test)
    testImplementation(platform(libs.junit5.bom))
    testImplementation(libs.junit5.jupiter)
    testRuntimeOnly(libs.junit5.platform.launcher)
    testImplementation(libs.kotlinx.serialization.json)
}

tasks.test {
    useJUnitPlatform()
    // The tests read the brands' data, and GapAuditTest also the sources of core.
    inputs.dir(layout.projectDirectory.dir("../data")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(layout.projectDirectory.dir("../core/src/main")).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("pairfree.data", dataDir.asFile.absolutePath)
}
