# ============================================================================
# FILE: podcast/proguard-rules.pro
# Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
# SPDX-License-Identifier: BSD-3-Clause
#
# WHAT IS THIS FILE?
#   Instructions for R8, the tool that shrinks the app when it is built by
#   removing code that is never used.
#
# WHY DOES IT EXIST?
#   Two reasons. The "dontwarn" lines silence warnings about optional
#   security libraries the app does not include. "dontobfuscate" keeps the
#   real names of the code's parts, so a crash report (CrashLog.kt) can be
#   read by a person.
#
# WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
#   The build may stop on those warnings, or crash reports would show
#   scrambled names.
# ============================================================================
# Media3, OkHttp and Compose ship their own consumer rules.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Keep class and method names readable so crash details can be diagnosed.
-dontobfuscate
