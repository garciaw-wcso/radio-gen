# Releasing

There are two different things to release. Words you do not know are in
`GLOSSARY.md`.

## A. Releasing an app to tablets

1. **Build it** from the builder website (`USING.md`).
2. **Read the report.** Make sure the stations or shows left out are ones you
   expected.
3. **Download the app** from the website. The website shows the file's
   fingerprint (`APK SHA-256`). The build log shows the fingerprint of the
   signing certificate.
4. **Upload it to device management** as an update to the existing app. The
   version number is already higher than the last build's.
5. **Pilot, then roll out.** Push to a small group of tablets first. Open the
   app on one, play something, rotate the tablet. Then push to the rest.

### Device management checklist

- Install as a managed internal app, with automatic updates for that app.
- Grant the **Notifications** permission ahead of time. The app shows its
  playback controls there. It asks otherwise, and works without it.
- Use device management's own app allowlist so that a web browser and an app
  store are not available. Each app's lock covers only that app.
- If the tablets' network restricts which sites can be reached, allow the
  podcast relay's address. The radio app needs the stations' own sites, which
  are listed in each build's report.

### The two apps install side by side

They have different app IDs (the repository variables `RADIO_APP_ID` and
`PODCAST_APP_ID`) and are signed with the same key.

## B. Publishing a change to the website or the relay

Publishing is done by GitHub, from this repository
(`.github/workflows/deploy-workers.yml`).

- It runs by itself whenever a change to the `worker/` folder is merged into
  the main branch.
- It can be run by hand: the repository's **Actions** tab, **Deploy Cloudflare
  Workers**, **Run workflow**.

This repository is the source of truth for both. A change made straight on
Cloudflare, or from one person's computer, is replaced the next time this
runs.

A change to the website or relay does **not** need a new app. A change to
`app/`, `podcast/` or `generator/` reaches tablets only through a new build.

### After changing a secret

Run **Deploy Cloudflare Workers** again so the website and relay pick up the
new value. Note that the relay's key is worked out from `RADIO_CI_SECRET`
unless `PODCAST_RELAY_KEY` is set. Changing either one changes the key, and
podcast apps built before the change are then refused by the relay until they
are rebuilt and reinstalled.
