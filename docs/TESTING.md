# Testing

This page says which checks are built into this repository and how to run
them. Words you do not know are in `GLOSSARY.md`.

**The short version.** Every build tests the list. The code is compiled on
every change. The repository does not yet contain automated tests of the
apps' behavior, so each organization should test the apps on its own tablets
before each release, and keep its own record of what it tested.

## 1. The list check (every build)

**Tool:** `generator/build_whitelist.py` (radio), `generator/build_podcasts.py`
(podcasts). Run by `.github/workflows/build-apk.yml`.

**Proves:** every station on the list answered with sound, and every site name
its stream uses was recorded. Every podcast feed was readable and had playable
episodes.

**Pass:** the build finishes. The report lists what was kept and what was left
out, with reasons. If nothing passes, the build stops.

**Does not prove:** anything about what a station or show broadcasts.

## 2. The compile check (every code change)

**Tool:** the same workflow, started with no build ID.

**Proves:** both apps compile against the sample lists, and the generators run.

**Pass:** a green result in the repository's **Actions** tab.

**Does not prove:** that the apps behave correctly when run.

## 3. The signature check (every build)

**Tool:** the step "Verify signature and fingerprint" in the workflow.

**Proves:** the finished app is signed, and with which certificate. The app
file's fingerprint is recorded and shown on the website.

## 4. The language check

**Tool:** `bash tools/check-language.sh`

**Proves:** no file in the repository uses a word on your organization's word
list. The list in `tools/language-word-list.txt` is empty until you fill it
in. The tool's own header explains how.

**Pass:** the last line is `PASS`.

## 5. On a tablet, before each release

About ten minutes. See also the accessibility checks in `ACCESSIBILITY.md`.

1. Open the app. It shows its list.
2. Play something. Sound starts. Turn the screen off: sound continues.
3. Rotate the tablet. Nothing is cut off and playback does not restart.
4. Radio: stop and play again. It reconnects to the live broadcast.
5. Podcasts: pause, close the app, open it again. The episode is under
   "In progress" at the right place.
6. Podcasts: press "Clear my listening history". "In progress" is empty.
7. Turn the network off and on. The app says it cannot reach the station or
   server, then recovers.

## What these checks do not cover

- They do not prove how the apps behave when run. Section 5 is done by a
  person, on a tablet.
- They say nothing about what a station or show broadcasts.
- Accessibility has its own checks. See `ACCESSIBILITY.md`.
