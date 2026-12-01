# License texts shown inside the apps

Both apps have an "About and licenses" screen. This folder holds what it
shows. Words you do not know are in `../docs/GLOSSARY.md`.

## Why this exists

The licenses of this software and of the libraries packed into the apps ask
that their notices and license text travel with every copy of an app. The
screen is how they travel.

## How the screen's text is put together

When an app is built, the task `collectLicenses` in each app's
`build.gradle.kts` joins five files, in this order, into one file packed
inside the app (`open_source_licenses.txt`):

| Order | File | What it is |
| --- | --- | --- |
| 1 | `licenses/ABOUT.txt` | A short introduction |
| 2 | `LICENSE` | This software's own license (BSD 3-Clause) |
| 3 | `licenses/LIBRARIES.txt` | The libraries packed into the apps, with their copyright holders |
| 4 | `licenses/APACHE-2.0.txt` | The Apache License, Version 2.0, word for word |
| 5 | `FONT-LICENSE-OFL.txt` | The typeface's license, word for word |

## Rules

- `APACHE-2.0.txt`, `LICENSE` and `FONT-LICENSE-OFL.txt` are legal texts.
  Never reword them.
- When a library is added to or removed from an app's `dependencies`, update
  `LIBRARIES.txt` and `../THIRD-PARTY-NOTICES.md` in the same change.
- In `ABOUT.txt` and `LIBRARIES.txt`, leave an empty line between
  paragraphs. The screen shows each paragraph as its own block.
