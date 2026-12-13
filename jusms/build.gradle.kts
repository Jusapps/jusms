import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

/**
 * Release signing comes from keystore.properties (never committed), or from
 * environment variables on a build server:
 *   storeFile=/path/to/upload.jks  storePassword=…  keyAlias=…  keyPassword=…
 * Without it, release builds use the debug key, which is fine for testing on
 * a phone but refused for a Play bundle (see the check below).
 */
val releaseKey: Properties? = rootProject.file("keystore.properties").takeIf { it.exists() }
    ?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }
    ?: System.getenv("JUSMS_STORE_FILE")?.let { file ->
        Properties().apply {
            setProperty("storeFile", file)
            setProperty("storePassword", System.getenv("JUSMS_STORE_PASSWORD").orEmpty())
            setProperty("keyAlias", System.getenv("JUSMS_KEY_ALIAS").orEmpty())
            setProperty("keyPassword", System.getenv("JUSMS_KEY_PASSWORD").orEmpty())
        }
    }

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    // Per-app language (Android 13+): the build lists the languages the app is
    // translated into, so Android's settings offer them.
    androidResources {
        generateLocaleConfig = true
        // Only the languages the app is translated into: add each new one
        // here. Libraries' strings in other languages would otherwise ship
        // (and Android would offer them all in the app's language setting).
        localeFilters += listOf("en")
    }
    namespace = "org.jusapps.jusms"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        // -Pjusms.applicationId=… builds the same app under another ID: used once to
        // update an older install (same signing key) so it can make a full backup.
        applicationId = (findProperty("jusms.applicationId") as String?) ?: "org.jusapps.jusms"
        minSdk = 29
        targetSdk = 36
        // Play needs versionCode to go up with every upload.
        versionCode = (findProperty("jusms.versionCode") as String?)?.toInt() ?: 1
        versionName = (findProperty("jusms.versionName") as String?) ?: "1.0.0"

        // The commit count, for the update check: a re-release under the same version still
        // counts as newer. -Pjusms.buildNumber=N sets it where there's no git history.
        val buildNumber = (findProperty("jusms.buildNumber") as String?)?.toInt()
            ?: runCatching {
                providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }
                    .standardOutput.asText.get().trim().toInt()
            }.getOrDefault(0)
        buildConfigField("int", "BUILD_NUMBER", buildNumber.toString())

        // Shown in Settings > About; set jusms.privacyUrl in gradle.properties.
        buildConfigField("String", "PRIVACY_POLICY_URL", "\"${findProperty("jusms.privacyUrl") ?: ""}\"")

        ndk {
            // Phones only. The model runs on the CPU; arm64 covers them.
            abiFilters += listOf("arm64-v8a")
        }
        externalNativeBuild {
            cmake {
                // llama.cpp is unusably slow unoptimised, so native code is
                // always a release build, even in a debug APK.
                arguments += listOf("-DCMAKE_BUILD_TYPE=Release")
                // Two C++ compiles at a time: llama.cpp's files take up to 1 GB each,
                // and all eight cores at once ran the machine out of memory.
                arguments += listOf("-DCMAKE_JOB_POOLS=compile=2;link=1", "-DCMAKE_JOB_POOL_COMPILE=compile", "-DCMAKE_JOB_POOL_LINK=link")
            }
        }
    }

    signingConfigs {
        releaseKey?.let { key ->
            create("release") {
                storeFile = file(key.getProperty("storeFile"))
                storePassword = key.getProperty("storePassword")
                keyAlias = key.getProperty("keyAlias")
                keyPassword = key.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            // Native symbols go into the bundle, so Play Console can show readable native crashes.
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
        }
    }

    packaging {
        // Native libraries stay uncompressed and page-aligned in the APK (16 KB pages included).
        jniLibs { useLegacyPackaging = false }
        resources {
            excludes += listOf(
                // Library version stamps and build metadata: nothing reads them.
                "META-INF/*.version",
                "META-INF/version-control-info.textproto",
                "kotlin-tooling-metadata.json",
                // Copies of the Apache licence, one per library: the app shows it once (assets/licenses).
                "META-INF/androidx/**",
                // Only kotlin-reflect reads these; the app doesn't use it.
                "kotlin/**.kotlin_builtins",
                // Coroutines debugger support, for debug tools only.
                "DebugProbesKt.bin",
            )
        }
    }
    // The dependency list goes to Play inside the bundle, not into APKs.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    // Frosted glass for the floating bottom bar (Apache 2.0). 1.7.x matches Compose 1.9 / Kotlin 2.2.
    implementation("dev.chrisbanes.haze:haze:1.7.1")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-process:2.9.4")
    implementation("androidx.navigation:navigation-compose:2.9.5")
    implementation("androidx.work:work-runtime-ktx:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
}

// A Play bundle must be signed with the upload key, never the debug key.
tasks.matching { it.name == "bundleRelease" }.configureEach {
    doFirst {
        if (releaseKey == null) throw GradleException(
            "No release key: create keystore.properties (see keystore.properties.example) or set JUSMS_STORE_FILE and friends."
        )
    }
}
