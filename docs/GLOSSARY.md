# Glossary

Every technical word used anywhere in this repository, in plain language.
Words are in alphabetical order.

**Access (Cloudflare Access).** Cloudflare's sign-in service. It stands in
front of the builder website and lets in only the people named in its policy.

**Allowlist.** A list of the only things permitted. Everything not on it is
refused. This repository also uses the older word *whitelist* in file names.

**APK.** The file format of an Android app. One APK file is one app.

**Asset.** A file packed inside an app, such as a picture or, here, the
approved list.

**AUD tag.** A long code Cloudflare Access gives each protected website. A
sign-in is valid only for the website whose AUD tag it carries.

**Build.** To turn source code into the finished file that actually runs. The
result is also called "a build".

**Build ID.** The name the builder website gives one build: a date, a time and
six random characters.

**Cloud build.** A build done on GitHub's build service instead of on a
person's computer. See *GitHub Actions*.

**Commit.** One saved state of a project in Git.

**Compose (Jetpack Compose).** Google's toolkit for drawing an Android app's
screens. Each piece of a screen is a function marked `@Composable`.

**Content security policy.** A list of rules a web page gives the browser
about where the page may load things from. The browser enforces the rules.

**Control.** Anything that prevents a problem. An *administrative* control is
a rule people are asked to follow. A *non-administrative* control is built in,
so it works whether or not anyone remembers it.

**CSV.** A plain text file of rows, with values separated by commas. Any
spreadsheet program can open and save one.

**Dependency.** A library that a program needs in order to work.

**Device management (MDM).** Software an organization uses to install apps on
its tablets and control their settings from one place.

**Enclosure.** The part of a podcast feed that gives the address of one
episode's sound or video file.

**Exported.** An Android word. A part of an app that is "exported" can be
started by other apps. A part that is not exported can be reached only from
inside its own app.

**Feed (RSS feed).** A file a podcast publishes, in a format called RSS,
listing its episodes and where each one's file is. Podcast apps read feeds.

**Fingerprint.** A code worked out from a file's contents (technical name:
SHA-256 hash). If one character of the file changes, the fingerprint changes
completely.

**Generator.** One of the two tools in `generator/` that test a list and write
the files an app is built from.

**Git.** The tool that records every change to the files in a project and who
made it. A project kept in Git is a *repository*.

**GitHub Actions.** GitHub's build service. It follows the instructions in
`.github/workflows/` on a fresh, temporary computer.

**Gradle.** The tool that builds Android apps from their source code.

**HLS.** A way of streaming in which the sound or video is cut into many small
files that are fetched one after another. Radio stations that use it work in
the radio app. Podcast video offered only this way does not pass through the
relay.

**Host (site name).** The name of a server, such as `stream.example.org`.

**Interceptor.** A piece of code that sees every network request an app makes
before it is sent, and can refuse it.

**JSON.** A common text format for structured information.

**Kotlin.** The programming language the two apps are written in.

**Library.** Ready-made code written by other people, used as a building
block.

**Live region.** A part of a screen whose changes a screen reader announces
without being asked.

**Manifest (Android).** A file in every Android app that states what the app
is called, what parts it has, and what it is allowed to do.

**Media session.** Android's standard way for a player to accept play and
pause commands from its own screen, the notification and headset buttons.

**OPML.** The list format podcast apps use to export subscriptions.

**Permission.** Something an Android app must ask for before it may do it,
such as using the network.

**Playlist (M3U, PLS).** A small file that points to a stream. Many stations
publish one instead of the stream's own address.

**Podcast Index.** An open, public directory of podcasts, used by the builder
website's search.

**Pull request.** A proposed change to a repository, shown for review before
it becomes part of the main copy.

**R2.** Cloudflare's file storage. The builder website keeps the lists, build
records and finished apps there.

**R8.** The tool that shrinks an Android app when it is built by removing code
that is never used.

**Radio Browser.** A free, public directory of internet radio stations, used
by the builder website's search.

**Redirect.** An answer from a server that says "ask over there instead". A
station's address often redirects to another server.

**Relay.** The small server the podcast app talks to. It fetches episodes from
publishers on the app's behalf, so publishers never see a tablet.

**Repository.** A project folder whose history is kept by Git.

**Screen reader.** Software that reads the screen aloud for people who cannot
see it. Android's is called TalkBack.

**Secret store.** A protected place in GitHub or Cloudflare where passwords
and keys are kept. Values in it can be used by a build but cannot be read back
by a person.

**Service (Android).** A part of an app that runs in the background with no
screen of its own. Both apps' players are services.

**Service token.** A sign-in made for a program instead of a person. The cloud
build uses one to get past Cloudflare Access.

**Signing key.** A secret file used to sign an app. Android accepts an update
only if it is signed with the same key as the app already installed.

**Stream.** Sound sent continuously over the network as it plays.

**Token.** A long secret code that proves who is asking.

**Tracker (tracking redirect).** A listening-measurement service a publisher
routes episode addresses through. It counts each request and passes the
listener on. The relay skips known ones.

**Version code.** A whole number in every Android app. An update installs only
if its number is higher.

**View model.** The part of an Android app that holds a screen's information
and outlives the screen being redrawn.

**WCAG.** The Web Content Accessibility Guidelines, the international standard
for accessibility. This repository aims for version 2.2, level AA.

**Whitelist.** See *allowlist*.

**Worker.** A small program that runs on Cloudflare's servers. The builder
website is one Worker. The podcast relay is another.

**Workflow.** A set of instructions for GitHub Actions.

**Wrangler.** Cloudflare's tool for publishing a Worker.
