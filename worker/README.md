# The builder website and the podcast relay

This folder holds two small programs that run on Cloudflare's servers
("Workers"). Words you do not know are in `../docs/GLOSSARY.md`.

| Program | What it is | Who reaches it | Settings file |
| --- | --- | --- | --- |
| The builder website | The pages where lists are edited and builds are started | Signed-in people, and the cloud build | `wrangler.toml` |
| The podcast relay | The one server the podcast app talks to | The podcast app on the tablets | `wrangler.relay.toml` |

## The files

| File | What it does |
| --- | --- |
| `src/index.js` | The website's front door. Checks who is asking, then passes the request on. Keeps build records. |
| `src/stations.js` | The radio page's server side: the saved station list, directory search, logo and preview fetching. |
| `src/podcasts.js` | The podcast page's server side: the saved show list, directory search, feed preview. |
| `src/feed.js` | Reads podcast feeds and picks which version of an episode to send. Used by the website and the relay. |
| `src/relay.js` | The podcast relay. |
| `src/page.js` | The radio page, and the look shared by both pages. |
| `src/podcasts.page.js` | The podcast page. |
| `src/page.client.js` | The script that runs in the visitor's browser on the radio page. |
| `src/podcasts.client.js` | The script that runs in the visitor's browser on the podcast page. |
| `wrangler.toml`, `wrangler.relay.toml` | Publishing settings. They hold no secrets. |
| `package.json` | Names the two libraries this folder needs. See below. |
| `package-lock.json` | The exact version of every library, written by the tool `npm`. Never edited by hand. |

## About package.json

`package.json` is in a format (JSON) that cannot carry notes, so its
explanation is here.

- `"private": true` means this can never be published to the public library
  store by accident.
- `"type": "module"` selects the modern way of splitting JavaScript across
  files.
- `"scripts"` gives two short commands: `npm run dev` runs the website on your
  own computer, and `npm run deploy` publishes it.
- `"dependencies"` has one entry, `fast-xml-parser`, which reads podcast
  feeds. It is the only outside code that runs as part of the website and
  relay.
- `"devDependencies"` has one entry, `wrangler`, Cloudflare's publishing tool.
  It is used to publish and is not part of what runs.

Adding a line to either list adds code nobody here wrote. Update
`../THIRD-PARTY-NOTICES.md` to match.

## Publishing

Publishing is done by GitHub. See `../docs/DEPLOYING.md`, part B.

## Running the website on your own computer (optional)

Only needed by someone changing the code in this folder. It needs Node.js 22.

1. In this folder, create a file named `.dev.vars` containing:
   ```
   DEV_ALLOW_UNAUTHENTICATED=true
   SKIP_DISPATCH=true
   CI_SECRET=<any 32 or more characters>
   ```
2. Run `npm ci`, then `npm run dev`.

`DEV_ALLOW_UNAUTHENTICATED` turns the sign-in check off and `SKIP_DISPATCH`
stops builds from really starting. **They are for a developer's own computer
only and must never be set on the published website.** `.dev.vars` is on the
list of files Git must not record.
