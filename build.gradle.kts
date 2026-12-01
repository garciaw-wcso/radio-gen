// ============================================================================
// FILE: build.gradle.kts
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
//
// WHAT IS THIS FILE?
//   The build settings shared by both apps: which versions of the Android
//   build tools and the Kotlin language tools are used.
//
// WHY DOES IT MATTER?
//   Fixing the versions here means every build, on any computer, uses the
//   same tools.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   Neither app can be built.
// ============================================================================
// WHAT: The three build add-ons and their versions: Android's app builder, Kotlin for
//       Android, and Kotlin's Compose add-on (Compose draws the screens). "apply false"
//       means they are only named here. Each app switches them on in its own build file.
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}
