# How a build works

A build turns a saved list into a signed app file. It is started from the
builder website and runs on GitHub's build service. Nobody needs a build
workstation. Words you do not know are in `GLOSSARY.md`.

## What happens, step by step

The instructions are in `.github/workflows/build-apk.yml`. Each step there has
a note explaining it. In short:

1. **The website records the build.** It gives the build an ID and the next
   version number, stores a copy of the saved list with it, and asks GitHub to
   start (`worker/src/index.js`, function `startJob`).
2. **GitHub starts a fresh, temporary computer** and fetches this repository.
3. **The build fetches its list from the website.** It proves who it is twice:
   with a service token for the sign-in in front of the website, and with a
   shared secret the website checks itself.
4. **The generator tests the list.**
   - Radio: `generator/build_whitelist.py` contacts every station, records
     every site name each stream uses, downloads logos, and writes the station
     list and the network rules.
   - Podcasts: `generator/build_podcasts.py` reads every feed, downloads and
     shrinks every cover, and writes the show list.
   Anything that fails is left out and named in the report.
5. **The app is compiled** with the list packed inside, and signed with the
   signing key from GitHub's secret store.
6. **The signature is checked** and the app file's fingerprint is worked out.
7. **The app and the report are sent back to the website**, which shows a
   download link and the fingerprint.
8. **The temporary computer is destroyed.** The signing key goes with it.

## The compile check

The same workflow also runs whenever the apps' code changes. With no build ID
it compiles both apps against the small lists in `samples/`, without testing
the stations, only to confirm the code still builds. Nothing is signed for
release and nothing is sent anywhere.

## If a build fails

Open the build on the website and follow **Build log**.

| What you see | What it usually means |
| --- | --- |
| "every station failed verification" or "no show passed the check" | The list's addresses could not be reached. Read the report. |
| A message about HTTP 302, 401 or 403 from the upload page | The sign-in in front of the website is refusing the build. Check the service token's policy (`SETUP.md`, step 6). |
| "RADIO_KEYSTORE_BASE64 secret is required" | The signing key is missing from the repository's secret store. |
| "PODCAST_RELAY_URL repository secret is required" | A podcast build needs the relay's address (`SETUP.md`). |
| Lines beginning `e:` | The apps' code does not compile. A recent code change is the cause. |

## Building on your own computer (optional)

This is only needed for someone changing the apps' code. It needs Android
Studio, or Java 17 with the Android building kit and Gradle 8.11.1.

```
python3 generator/build_whitelist.py samples/stations.csv --assets app/src/main/assets --res app/src/main/res
gradle :app:assembleDebug
```

```
python3 generator/build_podcasts.py samples/podcasts.csv --assets podcast/src/main/assets
gradle :podcast:assembleDebug
```

To run the website on your own computer, see `worker/README.md`.
