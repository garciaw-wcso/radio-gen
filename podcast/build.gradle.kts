// ============================================================================
// FILE: podcast/build.gradle.kts
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: In use. Run by the cloud build for every podcast app.
//
// WHAT IS THIS FILE?
//   The instructions Gradle (the build tool) follows to turn the podcast
//   app's code and the generated show list into one Android app file (an
//   APK).
//
// WHY DOES IT MATTER?
//   Three build settings here decide what the finished app can reach: the
//   relay's address, the key the app shows the relay, and the largest
//   video size it may ask for. The task "verifyShowList" stops the build
//   if there is no generated show list.
//
// HOW SETTINGS REACH IT
//   Each setting can be given on the build command as
//   -Ppodcast.<name>=value. The build workflow
//   (.github/workflows/build-apk.yml) does this. The signing key and the
//   relay key come from the build service's secret store, never from a
//   file in this repository.
//
// NEVER CHANGE WITHOUT REVIEW:
//   - RELAY_URL, RELAY_KEY and VIDEO_MAX_HEIGHT.
//   - The task "verifyShowList" and the line that makes the build wait
//     for it.
//   - The "dependencies" section. Every line adds code nobody here
//     wrote. THIRD-PARTY-NOTICES.md must be updated to match.
//   - Never write a password or key into this file.
// ============================================================================
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// WHAT: Read one build setting, or use a default when it is missing or blank.
// HOW:  Settings arrive as -Ppodcast.<name>=value on the build command.
fun prop(name: String, default: String): String =
    (project.findProperty(name) as String?)?.takeIf { it.isNotBlank() && it != "null" } ?: default

// WHAT: Make an app name safe to store in Android's text file format, by putting a
//       backslash before quote marks and backslashes.
fun escapeResString(s: String) = s.replace("\\", "\\\\").replace("'", "\\'").replace("\"", "\\\"")
// WHAT: Make a piece of text safe to write into generated program code, the same way.
fun escapeJava(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")

android {
    namespace = "org.washtenaw.sheriff.podcasts"
    compileSdk = 35

    defaultConfig {
        // WHAT: The app's unique ID on a device. Two apps with the same ID cannot both be
        //       installed, and an update must have the same ID as the app it replaces.
        // HOW:  The value here is only an example, used by compile checks. A real build is
        //       given its organization's own ID from the repository variable PODCAST_APP_ID
        //       (see .github/workflows/build-apk.yml), and is refused without one.
        // NOTE: Once an app is on devices, its ID must never change. A build with a new ID
        //       installs as a second app and cannot update the first.
        applicationId = prop("podcast.applicationId", "org.example.podcasts")
        // WHAT: The oldest Android version the app runs on (26 is Android 8.0).
        minSdk = 26
        targetSdk = 35
        // WHAT: A whole number that must go up with every release. Android refuses to
        //       install an update whose number is not higher.
        versionCode = prop("podcast.versionCode", "1").toInt()
        versionName = prop("podcast.versionName", "1.0.0")
        // WHAT: The name shown under the app's icon, set per build.
        resValue("string", "app_name", escapeResString(prop("podcast.appName", "Podcasts")))
        // WHAT: The address of the one server this app may contact (the relay), and the
        //       key it shows there.
        // WHY:  They are written into the app at build time, so the app cannot be pointed
        //       anywhere else afterwards.
        buildConfigField("String", "RELAY_URL", "\"${escapeJava(prop("podcast.relayUrl", "").trimEnd('/'))}\"")
        buildConfigField("String", "RELAY_KEY", "\"${escapeJava(prop("podcast.relayKey", ""))}\"")
        // WHAT: The tallest video this build may ask the relay for, in lines (480 means
        //       "480p"). 0 means audio only.
        // HOW:  Chosen on the builder page for each build. A value that is not a number
        //       from 0 to 4320 is treated as 0.
        val videoMax = prop("podcast.videoMaxHeight", "0").toIntOrNull()?.takeIf { it in 0..4320 } ?: 0
        buildConfigField("int", "VIDEO_MAX_HEIGHT", videoMax.toString())
    }

    // WHAT: Where the signing key comes from.
    // WHY:  Android only accepts an update signed with the same key as the installed app.
    //       The key file's location and passwords are read from environment variables so
    //       they never appear in this repository.
    // HOW:  When RADIO_KEYSTORE_PATH is not set, the app is built unsigned (useful for a
    //       compile check only). Both apps use the same key, which is why the names say
    //       RADIO.
    signingConfigs {
        create("release") {
            System.getenv("RADIO_KEYSTORE_PATH")?.let { path ->
                storeFile = file(path)
                storePassword = System.getenv("RADIO_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RADIO_KEY_ALIAS")
                keyPassword = System.getenv("RADIO_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // WHAT: Shrink the app by removing unused code and resources. See
            //       proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (System.getenv("RADIO_KEYSTORE_PATH") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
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
    kotlinOptions { jvmTarget = "17" }
    lint { checkReleaseBuilds = false }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

// WHAT: Refuse to build an app that has no generated show list.
// HOW:  Before any other build step, look for podcast/src/main/assets/podcasts.json. If it
//       is missing, stop and print the command that creates it.
val verifyShowList by tasks.registering {
    val list = layout.projectDirectory.file("src/main/assets/podcasts.json").asFile
    doLast {
        if (!list.exists()) {
            throw GradleException(
                "podcast/src/main/assets/podcasts.json is missing. Run:\n" +
                "  python3 generator/build_podcasts.py samples/podcasts.csv --assets podcast/src/main/assets"
            )
        }
    }
}
// WHAT: Put together the text shown on the app's "About and licenses" screen.
// WHY:  The licenses of this software and of the libraries below ask that their notices
//       travel with every copy of the app. See licenses/README.md.
// HOW:  Join five files from the top of the repository into one file, and tell the build
//       to pack that file into the app as "open_source_licenses.txt". It is rebuilt
//       whenever one of the five changes.
val licenseAssets = layout.buildDirectory.dir("generated/licenseAssets")
val collectLicenses by tasks.registering {
    val parts = listOf("licenses/ABOUT.txt", "LICENSE", "licenses/LIBRARIES.txt", "licenses/APACHE-2.0.txt", "FONT-LICENSE-OFL.txt")
        .map { rootProject.file(it) }
    val out = licenseAssets.map { it.file("open_source_licenses.txt") }
    inputs.files(parts)
    outputs.dir(licenseAssets)
    doLast {
        val rule = "\n\n" + "=".repeat(40) + "\n\n"
        out.get().asFile.apply { parentFile.mkdirs() }.writeText(parts.joinToString(rule) { it.readText().trim() } + "\n")
    }
}
android.sourceSets.getByName("main").assets.srcDir(licenseAssets)

tasks.named("preBuild") { dependsOn(verifyShowList, collectLicenses) }

// WHAT: The ready-made libraries packed into the app. Their licenses are listed in
//       THIRD-PARTY-NOTICES.md.
// HOW:  Compose draws the screen. Media3 (ExoPlayer) plays audio and video. OkHttp makes
//       the network connections, which is where the relay-only lock is enforced (Data.kt).
dependencies {
    val media3 = "1.5.1"
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
