plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val gg4SourceTest = providers.gradleProperty("gg4SourceTest").map { it == "true" }.orElse(false)

android {
    namespace = "com.ggtech.pgps4"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ggtech.gg4"
        minSdk = 31
        targetSdk = 35
        manifestPlaceholders["gg4AppLabel"] = "GG4"
        versionCode = 2
        versionName = "0.1.1"

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        externalNativeBuild {
            cmake {
                cppFlags += "-std=gnu++20"
            }
        }
    }

    // Local debug builds install alongside the signed GG4 baseline.
    buildTypes {
        getByName("debug") {
            // The V2 candidate installs alongside both GG4 and older test APKs.
            if (providers.gradleProperty("gg4MotionTest").orNull == "true") {
                val githubMotionTest = providers.gradleProperty("gg4MotionCi").orNull == "true"
                applicationIdSuffix = if (githubMotionTest) ".motionci" else ".motion"
                versionNameSuffix = if (githubMotionTest) "-motion-ci" else "-motion-test"
                manifestPlaceholders["gg4AppLabel"] = if (githubMotionTest) "GG4 Motion GitHub Test" else "GG4 Motion Test"
            } else if (gg4SourceTest.get()) {
                applicationIdSuffix = ".sourcev2"
            } else {
                applicationIdSuffix = ".dev"
                versionNameSuffix = "-dev"
            }
        }
    }

    buildFeatures {
        compose = true
    }

    androidResources {
        noCompress += listOf("zbin", "sha256", "so", "zip")
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += "**/libbachata_native_runtime.so"
            pickFirsts += setOf("**/libc++_shared.so")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    val composeBom = platform("androidx.compose:compose-bom:2024.10.00")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.collection:collection:1.4.5")
    compileOnly(fileTree(mapOf("dir" to "compile-libs", "include" to listOf("*.jar"))))
}
