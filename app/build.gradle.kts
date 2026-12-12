plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// versionCode is the number of commits on the built branch, so every build of
// master gets a larger one, and the self-updater can compare them. CI checks
// out the full history for this.
val commitCount: Int = providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }
    .standardOutput.asText.get().trim().toInt()
val commitSha: String = providers.exec { commandLine("git", "rev-parse", "--short=12", "HEAD") }
    .standardOutput.asText.get().trim()

// Release signing comes only from the environment (CI's GitHub secrets).
val releaseKeystore: String? = System.getenv("FRESHCOAT_KEYSTORE")

android {
    namespace = "com.tomsawyerlabs.freshcoat"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.tomsawyerlabs.freshcoat"
        minSdk {
            version = release(28)
        }
        targetSdk {
            version = release(37)
        }
        versionCode = commitCount
        versionName = commitSha
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("FRESHCOAT_KEYSTORE_PASSWORD")
                    ?: error("FRESHCOAT_KEYSTORE_PASSWORD is required with FRESHCOAT_KEYSTORE")
                keyAlias = System.getenv("FRESHCOAT_KEY_ALIAS")
                    ?: error("FRESHCOAT_KEY_ALIAS is required with FRESHCOAT_KEYSTORE")
                keyPassword = System.getenv("FRESHCOAT_KEY_PASSWORD")
                    ?: error("FRESHCOAT_KEY_PASSWORD is required with FRESHCOAT_KEYSTORE")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

// An unsigned release APK can't update the installed app, so building one is
// an error rather than a quiet fallback.
tasks.matching { it.name == "assembleRelease" }.configureEach {
    doFirst {
        if (releaseKeystore == null) {
            throw GradleException("Release builds need FRESHCOAT_KEYSTORE and its passwords in the environment")
        }
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.process)
    implementation(libs.okhttp)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.android)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
