# Updating

Words you do not know are in `GLOSSARY.md`.

## What does not need an update

Changing the list of stations or shows needs no code change. Use the builder
website (`USING.md`).

## Updating the libraries

The apps and the website are built from other people's libraries, listed in
`THIRD-PARTY-NOTICES.md`. Their versions are fixed, so nothing changes until
someone changes it on purpose.

### Where the versions are written

| What | File |
| --- | --- |
| Android build tools and Kotlin | `build.gradle.kts` |
| The radio app's libraries | `app/build.gradle.kts`, section `dependencies` |
| The podcast app's libraries | `podcast/build.gradle.kts`, section `dependencies` |
| The website's libraries | `worker/package.json`, with exact versions in `worker/package-lock.json` |
| The tools the cloud build installs | `.github/workflows/build-apk.yml` and `deploy-workers.yml` |

The Android versions in use were chosen because they work together. Change
them together, as a set.

### Steps

1. Change the version on a new branch and open a pull request. The compile
   check runs by itself.
2. Read the library's own notes on what changed between the two versions.
3. For the apps: make a build from the branch, install it on one tablet, and
   run the release checks in `TESTING.md` and `ACCESSIBILITY.md`.
4. For the website: run it on your own computer (`worker/README.md`) and try
   each page.
5. Update `THIRD-PARTY-NOTICES.md` if a library was added, removed, or changed
   its license.
6. Merge. A website change publishes itself. An app change reaches tablets
   with the next build.

### When to update

- When a library announces a security fix that applies to how it is used here.
- When Android requires apps to be built for a newer version.
- Otherwise, on a schedule the owner of this repository sets.

## Changing the apps' own code

Every file's header says what must not be changed without review, and
`DESIGN.md` says why. After any change:

1. Keep the file's comments true. A comment that no longer matches the code
   is worse than none.
2. Update the `STATUS` line and `TESTING.md` to say what has and has not been
   run.
3. Run `bash tools/check-language.sh`.
