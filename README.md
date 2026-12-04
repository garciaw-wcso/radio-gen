# radio-gen: a builder for whitelisted radio and podcast apps

## What this repository is

This repository holds everything needed to make two Android apps for tablets
an organization manages, and the small website used to make them. It was
written by the Washtenaw County Sheriff's Office (WCSO) and is shared so that
others can use and improve it.

- **The radio app** plays a fixed list of approved internet radio stations and
  nothing else.
- **The podcast app** plays a fixed list of approved podcasts and nothing else.

Neither app has a place to type an address. The approved list is written into
each app when it is built. Changing the list means building a new version of
the app and installing it through device management.

It holds five things, kept apart on purpose:

1. **The radio app** (`app/`).
2. **The podcast app** (`podcast/`).
3. **The builder website and the podcast relay** (`worker/`). The website is
   where the lists are edited and builds are started. The relay is the one
   server the podcast app talks to.
4. **The generators** (`generator/`). They test every station and feed and
   turn a list into the files an app is built from.
5. **Documentation and tools** (`docs/`, `tools/`, `samples/`).

You should not need to be a software engineer to deploy this. Every file explains
itself in plain language, and every technical word is defined in
`docs/GLOSSARY.md`.

## Start here

| If you want to... | Read |
| --- | --- |
| Add or remove stations or shows, and make a new app | `docs/USING.md` |
| Understand how the apps are kept to their approved lists | `docs/DESIGN.md` |
| Report a security problem | `SECURITY.md` |
| Propose a change | `CONTRIBUTING.md` |
| Understand what happens during a build | `docs/BUILDING.md` |
| Release an app to tablets, or publish a change to the website | `docs/DEPLOYING.md` |
| Set everything up from nothing | `docs/SETUP.md` |
| Check accessibility | `docs/ACCESSIBILITY.md` |
| Know which checks are built in, and what to test yourself | `docs/TESTING.md` |
| Move to newer versions of the libraries | `docs/UPDATING.md` |
| See whose code the apps are built from | `THIRD-PARTY-NOTICES.md` |
| Look up a word | `docs/GLOSSARY.md` |

## How the pieces fit

```
 A person (browser)            Cloudflare                         GitHub's build service
 ------------------            ----------                         ----------------------
 Builder website   --list-->   website + storage   --start-->     1. fetch the saved list
 (behind a sign-in)            keeps the lists,                   2. test every station or feed
       ^                       build records and                  3. compile and sign the app
       |                       finished apps
       +---- download app <------------ app + report <------------+

 The person then installs the app on the tablets through device management.

 Podcast app on a tablet  <---->  Podcast relay (Cloudflare)  <---->  Podcast publishers
 (talks to the relay only)        (serves approved shows only)
```

## The standards this repository follows

1. **Document for a non-engineer.** Every file begins with a box that says
   what the file is, why it exists, and what happens if it is removed or
   broken. Every part inside a file has a note saying WHAT it is, and where it
   helps, WHY it is there and HOW it works. The reader in mind is an IT
   generalist.
2. **Say what has and has not been run.** A file's `STATUS` line says
   plainly whether its code has been run on a tablet or has only been written
   and compiled.
3. **Neutral language.** Nothing here describes the setting or the people the
   apps are deployed for. `tools/check-language.sh` checks this.
4. **Accessible.** The apps and the website aim to meet WCAG 2.2 level AA.
   See `docs/ACCESSIBILITY.md`.
5. **Listening history stays on the tablet.** The podcast app remembers where
   a listener stopped. That record is kept on the tablet only and is never
   sent to the relay or anyone else. The app has a "Clear my listening history"
   button.
6. **No secrets in the repository.** Signing keys, passwords and tokens are
   kept in the secret stores of GitHub and Cloudflare, never in a file here.
7. **Nothing that belongs to one organization is written into the code.**
   Names, addresses and app IDs are settings. See `docs/SETUP.md`, step 3.

## What is in each folder

```
README.md                  This file.
LICENSE                    This software's license (BSD 3-Clause).
SECURITY.md                How to report a security problem.
CONTRIBUTING.md            How to propose a change.
THIRD-PARTY-NOTICES.md     Licenses of the libraries the apps and website are built from.
licenses/                  The license texts shown inside the apps.
FONT-LICENSE-OFL.txt       The license of the typeface packed into both apps.
app/                       The radio app (Android, written in Kotlin).
podcast/                   The podcast app (Android, written in Kotlin).
generator/                 The two tools that test a list and prepare it for a build.
worker/                    The builder website and the podcast relay (Cloudflare Workers).
samples/                   Small example lists, used for compile checks. See samples/README.md.
docs/                      Step-by-step guides and the glossary.
tools/                     The language check.
.github/workflows/         Instructions for GitHub's build service: one builds apps, one publishes the website.
settings.gradle.kts        \
build.gradle.kts            > Settings for Gradle, the tool that builds the two apps.
gradle.properties          /
.gitignore                 Files Git must not record (build leftovers, generated lists, keys).
```

## License

Copyright (c) 2026, Washtenaw County Sheriff's Office. Released under the BSD
3-Clause License. See the file `LICENSE`.

That license covers the code and documents in this repository. The libraries
the apps are built from keep their own licenses (`THIRD-PARTY-NOTICES.md`).
Station names and logos, and podcast names, covers and episodes, belong to
their owners.

This software is provided as is, with no warranty. Each file's `STATUS` line
says whether that file's code has been run on a tablet. Test the apps on your
own tablets before you rely on them (`docs/TESTING.md`).

## Three things never to do

1. Never save a signing key, password or token into this repository.
2. Never edit the generated lists by hand (`whitelist.json`,
   `podcasts.json`). They are written fresh by the generators for every build,
   from the list saved on the builder website.
3. Never weaken or remove a part marked `NEVER CHANGE WITHOUT REVIEW` without a
   second person reading the change. Those parts are what keep each app to its
   approved list.

## If you run your own copy

Keep your working copy **private**. Its build records hold your approved
lists and your finished apps. `docs/SETUP.md` explains why and how.
