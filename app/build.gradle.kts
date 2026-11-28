import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// Release signing material lives outside the repo, in ~/setlist-release/ (PRD M6):
// setlist.jks and keystore.properties, created once by scripts/make-keystore.sh.
// Every release must be signed with this one key, or updates cannot install over
// the app and keep its data. Neither file is ever committed.
val releaseDir = File(System.getenv("SETLIST_RELEASE_DIR") ?: "${System.getProperty("user.home")}/setlist-release")
val keystoreProperties = Properties().apply {
    val file = File(releaseDir, "keystore.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
val hasReleaseKey = keystoreProperties.getProperty("storeFile") != null

android {
    namespace = "app.setlist"
    // Compile against the newest stable platform (37.2); target and test on Android 17 (API 37).
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // The application id is permanent: changing it would stop updates from
        // installing over the existing app and its data.
        applicationId = "app.setlist"
        minSdk = 29
        targetSdk = 37
        // scripts/release.sh passes the number of commits as the version code
        // (-Psetlist.versionCode=N), so every release has a higher one than the last
        // and installs over it. Debug builds use 1. The version name ends with the
        // version code, so Settings shows exactly which build is installed.
        val code = (findProperty("setlist.versionCode") as String?)?.toInt() ?: 1
        versionCode = code
        versionName = "1.0.$code"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // A test that hangs fails after two minutes instead of holding the shared
        // emulator (and every other worktree's test run) forever.
        testInstrumentationRunnerArguments["timeout_msec"] = "120000"
    }

    signingConfigs {
        create("release") {
            if (hasReleaseKey) {
                storeFile = File(releaseDir, keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // No code shrinking: the app is small and installed on one phone, and an
            // unshrunk build behaves exactly like the build the tests run against.
            isMinifyEnabled = false
            signingConfig = if (hasReleaseKey) signingConfigs.getByName("release") else null
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets {
        // Exported Room schemas are read by the migration tests.
        getByName("androidTest").assets.directories.add("$projectDir/schemas")
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    jvmToolchain(17)
}

// A release APK without the release key would be unsigned and could not be installed.
tasks.matching { it.name == "packageRelease" }.configureEach {
    val keyPresent = hasReleaseKey
    val where = releaseDir.path
    doFirst {
        check(keyPresent) { "No release key in $where. Run scripts/make-keystore.sh once, then build again." }
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    implementation(libs.room.runtime)
    ksp(libs.room.compiler)

    implementation(libs.kotlinx.coroutines.android)
    // Used for the JSON backup file (PRD 4.9). Declared at app level so the app and
    // its tests agree on one version: Navigation pulls in an older one, and the
    // Room migration test helper needs a newer one.
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
