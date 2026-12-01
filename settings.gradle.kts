// ============================================================================
// FILE: settings.gradle.kts
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
//
// WHAT IS THIS FILE?
//   The first file Gradle (the build tool) reads. It names the project,
//   lists its two apps, and says where libraries may be downloaded from.
//
// WHY DOES IT MATTER?
//   Libraries come only from the three public stores named here: Google's,
//   Maven Central, and the Gradle plugin store. "FAIL_ON_PROJECT_REPOS"
//   stops either app from quietly adding another source.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   Neither app can be built.
//
// NEVER CHANGE WITHOUT REVIEW:
//   The two "repositories" lists. Adding a source adds a place code can
//   come from.
// ============================================================================
// WHAT: Where the build tool's own add-ons ("plugins") are downloaded from.
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
// WHAT: Where the apps' libraries are downloaded from, and the rule that no other source
//       may be added.
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
// WHAT: The project's name, and its two apps: "app" is the radio app, "podcast" is the
//       podcast app.
rootProject.name = "radiogen"
include(":app")
include(":podcast")
