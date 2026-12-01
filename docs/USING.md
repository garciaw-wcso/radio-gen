# Using the builder website

This guide covers the everyday work: changing a list and making a new app.
Words you do not know are in `GLOSSARY.md`.

The website has two pages, **Radio** and **Podcasts**, chosen from the menu at
the top. Both work the same way.

## The idea to hold on to

Each page has two copies of its list.

- The **saved** list is the approved list. Builds use it. For podcasts, the
  relay obeys it too.
- The list **on screen** is a working copy. Nothing you do to it counts until
  you press **Save list**.

Every save is numbered and recorded under **Change history** with the email of
the person who saved, and what they added, removed or edited.

## Radio: change the list and build

1. **Find stations.** Search by name or genre ("jazz", "gospel", "noticias").
   Results come from the public Radio Browser directory. Press **Listen** to
   hear a station, then **Add**.
   - Not in the directory? Open **Add a station by its stream link** and paste
     the link.
   - Have a spreadsheet or playlist? Open **Import stations from a file**.
2. **Tidy the list.** Edit names, genres and languages right in the list.
   Genres become the filter buttons in the app. **Remove** has an Undo.
3. **Save list.**
4. **Build APK from saved list.** Give the app a name and a version label, or
   leave the defaults.
5. Wait about 5 to 8 minutes. Read the **Station report**, press **Download
   APK**, and release it as described in `DEPLOYING.md`.

### Station list files

Up to 10 files can be imported or uploaded for one build, in any mix.

**CSV** (recommended). Only `name` and `stream_url` are required.

| Column | Example |
| --- | --- |
| name | WKAR 90.5 |
| stream_url | A stream address, or a `.pls` or `.m3u` link (the builder opens it and uses the stream inside) |
| genre | News, Talk (separated by commas) |
| country, language | US, English |
| logo_url | A PNG, JPEG or WebP picture under 512 KB |
| radiobrowser_id | A Radio Browser station ID, used instead of stream_url |
| extra_hosts | Only if a station needs another server. See "Things to know" |

**M3U, M3U8 and PLS** playlist files. Each entry becomes a station.

**Radio Browser IDs** (`.txt`). One station ID per line. The builder fetches
the name, stream, genre, country and logo from the directory.

### What the station report tells you

Every build tests every stream. Stations that cannot be reached, that turn out
to be web pages, or whose links are broken are **left out of the app** and
listed in the report with the reason. The report also lists every site name the
app will be allowed to contact.

### Listening before adding

A station on an unencrypted link is played through the website's own server. A
few stations on unusual network ports cannot be previewed this way. That does
not mean they are broken. The build tests them properly.

## Podcasts: change the list and build

1. **Find shows.** Search the Podcast Index directory, or open **Add a show by
   its RSS feed link** and paste a feed address. Press **Preview** to see the
   show's details and newest episodes, and to listen to one.
2. **Save list.** A show is live for the tablets only once the list is saved.
3. **Build podcast APK from saved list.** Choose the **Video** setting (see
   below).
4. Wait, read the report, download and release, as for radio.

### What needs a new app, and what does not

| Change | Needs a new app? |
| --- | --- |
| Add a show | Yes. The app's show list is written in at build time. |
| Remove a show | **No.** Save the list. The relay stops serving that show within about half a minute. The show's cover stays in the app until the next build, but its episodes will not load. |
| New episodes of an approved show | No. They arrive on their own. |

### The Video setting

Some podcasts publish video. The setting chooses the largest picture size a
build may play: Off (audio only), or up to 360p, 480p, 720p or 1080p.

- For each episode the tablet gets the largest version at or under the limit.
- Many shows offer only one video file. If it is larger than the limit, it
  plays anyway.
- With video off, tablets get each show's audio version when one exists.
- Video uses roughly 10 to 20 times the data of audio.

### Importing a list from a file

Open **Import shows from a file**. It accepts:

- **CSV.** It needs a `feed_url` column. `name`, `genre`, `language` and
  `author` are optional. Common headings such as `rss` or `url` also work.
  **Download a CSV template** gives a file with the right headings.
- **OPML**, the format podcast apps use to export subscriptions.

Every feed in the file is checked before anything is added. A review table
marks each row **Ready**, **Not a working feed** (with the reason), **Not a web
link**, or **Already on the list**. Tick the shows you want and press **Add
selected shows**. Nothing is saved until you press **Save list**.

### Exporting a list

**Export this list** downloads the saved list as CSV or OPML. Another
organization can import that file as a starting point, review it, and save its
own copy. The two lists are separate from then on.

## Things to know

- **Song titles come from the station.** Many stations send "now playing"
  text, and it is whatever the station sends. To hide it, untick *Show the
  song or show title* when building.
- **A list is only as good as its review.** Radio Browser and the Podcast
  Index are public directories. Stations and shows change. Look over the lists
  from time to time. A rebuild tests every station again.
- **New episodes are not reviewed first.** Episodes of an approved show reach
  the tablets as the publisher releases them.
- **Stations that move between servers.** Some services pass listeners on to
  numbered servers such as `12345.live.example.com`. The builder notices this
  and allows that whole name for that station (the report says so). If a
  station plays in a browser but the app says it "tried to connect to a server
  that isn't approved", add the missing server name to that station's
  `extra_hosts` and rebuild.
- **Kinds of stream the radio app plays.** MP3, AAC, Ogg and FLAC streams, and
  HLS. Other kinds are not supported.
- **Version numbers take care of themselves.** Each build gets a higher
  version number than the last, and every app is signed with the same key, so
  device management can install it over the previous version.
