import com.android.build.api.artifact.SingleArtifact
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// 0.1 to 0.10, then 1.0 to 1.10, then 2.0 and so on. The release workflow raises it.
val version = rootProject.file("VERSION").readText().trim()
val (major, minor) = version.split(".").map { it.toInt() }

android {
    namespace = "app.aerobuds"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "app.aerobuds"
        minSdk = 26
        // Not 37: Android 17 would then silence "find my phone" without any error once the system has restarted its service.
        targetSdk = 36
        // One higher for every version: 0.10 is 11, 1.0 is 12.
        versionCode = major * 11 + minor + 1
        versionName = version
    }

    // The key is never in the repository. Without these variables the release APK stays unsigned.
    val keystore = System.getenv("AEROBUDS_KEYSTORE")?.takeIf { it.isNotBlank() }
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("AEROBUDS_KEYSTORE_PASSWORD")
            keyAlias = "aerobuds"
            keyPassword = System.getenv("AEROBUDS_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // The app speaks English only, so the libraries' translations are dead weight.
    androidResources { localeFilters += "en" }
    dependenciesInfo {
        // Only Google can read this list, so the APK goes without. A bundle keeps it: Google Play should see
        // that the app uses hidden APIs for AirPods.
        includeInApk = false
        includeInBundle = true
    }
}

/** Fails the build if the merged manifest requests anything outside [allowed], or a scan that could tell where the phone is. */
abstract class VerifyPermissions : DefaultTask() {
    @get:InputFile abstract val mergedManifest: RegularFileProperty
    @get:OutputFile abstract val checkedManifest: RegularFileProperty
    /** Permission name to required `maxSdkVersion`, empty for none. */
    @get:Input abstract val allowed: MapProperty<String, String>

    @TaskAction fun verify() {
        val android = "http://schemas.android.com/apk/res/android"
        val file = mergedManifest.get().asFile
        val root = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(file).documentElement
        val children = (0 until root.childNodes.length).mapNotNull { root.childNodes.item(it) as? Element }
        val limits = allowed.get()
        val bad = children.filter { it.tagName.startsWith("uses-permission") }.mapNotNull {
            val name = it.getAttributeNS(android, "name")
            val max = it.getAttributeNS(android, "maxSdkVersion")
            val flags = it.getAttributeNS(android, "usesPermissionFlags").split("|")
            when {
                name !in limits -> name
                limits[name] != "" && limits[name] != max -> "$name (needs maxSdkVersion=${limits[name]})"
                name == "android.permission.BLUETOOTH_SCAN" && "neverForLocation" !in flags -> "$name (needs usesPermissionFlags=neverForLocation)"
                else -> null
            }
        }
        if (bad.isNotEmpty()) throw GradleException("Permissions not on the allowlist in the merged manifest: ${bad.joinToString()}")
        file.copyTo(checkedManifest.get().asFile, overwrite = true)
    }
}

// Sits in the manifest pipeline, so no APK or bundle of any variant can be built without passing it.
androidComponents {
    onVariants { variant ->
        val check = tasks.register<VerifyPermissions>("verify${variant.name.replaceFirstChar { it.uppercase() }}Permissions") {
            allowed.put("android.permission.BLUETOOTH_CONNECT", "")
            allowed.put("android.permission.BLUETOOTH", "31")
            allowed.put("android.permission.BLUETOOTH_SCAN", "")
            allowed.put("android.permission.MODIFY_AUDIO_SETTINGS", "")
            allowed.put("android.permission.FOREGROUND_SERVICE", "")
            allowed.put("android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE", "")
            allowed.put("android.permission.POST_NOTIFICATIONS", "")
            // Declared by androidx.core: signature-level, private to this app, grants access to nothing.
            allowed.put("${variant.applicationId.get()}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION", "")
        }
        variant.artifacts.use(check)
            .wiredWithFiles(VerifyPermissions::mergedManifest, VerifyPermissions::checkedManifest)
            .toTransform(SingleArtifact.MERGED_MANIFEST)
    }
}

dependencies {
    implementation(project(":headsets"))
    implementation(project(":pairfree:core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
    // Opens the channel AirPods use; see bt/Sockets.kt.
    implementation(libs.hidden.api.bypass)
    testImplementation(libs.junit)
}
