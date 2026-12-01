# Third-party notices

The apps and the website are built from ready-made pieces of code written by
other people, called libraries. Each library has a license: the terms under
which its authors allow it to be used. This file lists them.

All of the licenses below are "permissive": they allow use, including inside
an organization, as long as the library's copyright notice and license text
are kept with any copy that is passed on.

**How the licenses were found.** The website's libraries (the second table)
were read from the libraries' own files on December 1, 2026. The Android and
build-tool licenses (the other tables) are the licenses those projects are
well known to use. They were **not** looked up again on that date and should
be confirmed against each project's own page before relying on them.

**How the notices travel with the apps.** Each app has an "About and
licenses" screen that shows this software's license, the libraries packed into
the app, and the full text of the Apache License and of the typeface's
license. See `licenses/README.md`. The screen is written and compiles. It has
not yet been looked at on a tablet.

## Packed into both Android apps

Versions are written in `app/build.gradle.kts` and `podcast/build.gradle.kts`.
Each of these also brings in further libraries of its own from the same
projects.

| Library | Version | License |
| --- | --- | --- |
| Jetpack Compose (ui, material3, material-icons-core) | set 2024.12.01 | Apache 2.0 |
| AndroidX Activity Compose | 1.9.3 | Apache 2.0 |
| AndroidX Core KTX | 1.15.0 | Apache 2.0 |
| AndroidX Lifecycle (viewmodel-compose, runtime-compose) | 2.8.7 | Apache 2.0 |
| AndroidX Media3 (exoplayer, datasource-okhttp, session) | 1.5.1 | Apache 2.0 |
| AndroidX Media3 exoplayer-hls (radio app only) | 1.5.1 | Apache 2.0 |
| AndroidX Media3 ui (podcast app only) | 1.5.1 | Apache 2.0 |
| OkHttp | 4.12.0 | Apache 2.0 |
| Kotlin standard library | 2.0.21 | Apache 2.0 |
| Atkinson Hyperlegible typeface | | SIL Open Font License 1.1. Full text in `FONT-LICENSE-OFL.txt` |

## Part of the builder website and the relay

Versions are fixed in `worker/package-lock.json`.

| Library | Version | Declared license | Shipped? |
| --- | --- | --- | --- |
| fast-xml-parser | 4.5.3 | MIT | Yes. Reads podcast feeds |
| strnum | 1.1.2 | MIT | Yes. Used by fast-xml-parser |
| wrangler | 4.x | MIT or Apache 2.0 | No. Cloudflare's publishing tool, used only to publish |

## Used by the generators

| Library | Version | License | Notes |
| --- | --- | --- | --- |
| Python standard library | 3.12 | Python Software Foundation License | The station generator uses nothing else |
| Pillow | newest at build time | MIT-CMU | Shrinks podcast covers. Used only during a build and left out of the app |

## Used only to build

| Tool | Version | License |
| --- | --- | --- |
| Android Gradle Plugin | 8.7.3 | Apache 2.0 |
| Gradle | 8.11.1 | Apache 2.0 |
| Kotlin compiler and Compose compiler add-on | 2.0.21 | Apache 2.0 |
| GitHub's ready-made workflow steps (checkout, setup-java, setup-node, setup-python, setup-gradle, upload-artifact) | as written in `.github/workflows/` | MIT |

## Services, which have terms of use instead of licenses

These are not code in this repository. Each has its own terms, and anyone
setting this project up for another organization needs their own accounts.

| Service | Used for |
| --- | --- |
| Cloudflare (Workers, R2, Access) | Running the website and relay, storage, sign-in |
| GitHub (Actions) | Building the apps and publishing the website |
| Radio Browser | Station directory search |
| Podcast Index | Podcast directory search |

## This software's own license

The code in this repository is released under the BSD 3-Clause License. See
the file `LICENSE`. That license covers the code and documents written for
this project. It does not cover the libraries above, which keep their own
licenses, or the typeface, which keeps the SIL Open Font License.

## Not covered by any of the above

Station names and logos, podcast names, covers and episodes belong to their
owners.
