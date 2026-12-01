# How the apps are kept to their lists

This page explains the design in general terms: what each app can reach, and
which parts of the code are responsible. It is the map to the parts marked
`NEVER CHANGE WITHOUT REVIEW`. Words you do not know are in `GLOSSARY.md`.

Each organization that uses this software should keep its own record of the
risks it has identified, how each is controlled, and what it has tested. Keep
that record with the organization's own files. A public repository is the
wrong place for it.

## The idea

The approved list is written into each app when the app is built. There is no
settings screen, no address box, and no way to hand the app a link from
outside. Changing the list means building a new version and installing it
through device management.

Behind that idea, each app has several protections that do not depend on one
another.

## The radio app

1. **The list is packed into the app.** The app has no code that adds a
   station while it runs (`Whitelist.kt`).
2. **Only the app's icon can start it.** It accepts no links, files or shared
   items from other apps, and its background player can be reached only from
   its own screen (`AndroidManifest.xml`).
3. **The player takes a station ID, never an address.** Whatever address a
   request carries is discarded and replaced by the one in the packed list
   (`PlaybackService.kt`, `LockedSessionCallback`).
4. **Every network connection is checked.** Each connection, including each
   step of a redirect, must go to a site name recorded for an approved
   station. Any other is refused before it opens (`HostAllowlist.kt`).
5. **Unencrypted connections are limited** to the sites of stations that need
   them (the generated `network_security_config.xml`).
6. **Pictures are packed in at build time,** so the app fetches nothing but
   sound (`generator/build_whitelist.py`).

The site names in point 4 are worked out by testing every station when the app
is built, and are listed in each build's report for a person to read.

## The podcast app

1. **The show list is packed into the app** (`Data.kt`, `ShowList`).
2. **The app talks to one server only:** your organization's relay, over an
   encrypted connection. This is checked for every connection and every step
   of a redirect (`Data.kt`, `RelayOnly`). The relay's address is written into
   the app at build time.
3. **The app never learns where an episode's file really is.** It asks the
   relay for an episode by show ID and episode ID.
4. **The player takes IDs, never an address,** and the show must be on the
   packed list (`PlaybackService.kt`, `LockedSessionCallback`).
5. **Covers are packed in at build time.**

## The podcast relay

1. **It serves only shows on the saved list.** Removing a show from the list
   and saving stops that show within about half a minute, without a new app
   (`relay.js`, `approvedShow`).
2. **It answers only requests that carry the app's key** (`relay.js`,
   `keyOk`).
3. **It has no search and takes no address from a caller.** It fetches only
   addresses found in an approved show's own feed, and passes along only sound
   and video.
4. **Publishers see the relay, never a tablet.** Known tracking services are
   skipped (`feed.js`, `unwrapTrackers`). Requests from the app carry no
   device, person or listening-position information.

## Listening history

The podcast app remembers where a listener stopped. That record is kept in the
app's private storage on the tablet. No code sends it anywhere, the app is
excluded from device backups, and the listener can erase it with "Clear my
listening history".

## The builder website

1. **A sign-in stands in front of it** (Cloudflare Access), and the website
   checks every sign-in itself (`index.js`, `accessUser`).
2. **The build proves who it is separately,** with a shared secret
   (`index.js`, `ciAuthorized`).
3. **Every save is numbered and records who made it.**
4. **Values typed into the website are treated as data.** They are checked for
   safe characters, never pasted into a command, and made safe before being
   shown on a page.
5. **The signing key is used only during a build,** on a temporary computer
   that is destroyed afterwards. It is never stored in the repository.

## What this software does not do

- **It does not review what stations and shows broadcast.** Episodes of an
  approved show arrive as the publisher releases them. Song titles are
  whatever a station sends, and can be turned off per build.
- **Each app's lock covers only that app.** Keeping other apps and a web
  browser off the tablets is the job of device management.
- **It is provided as is.** See the file `LICENSE`.
