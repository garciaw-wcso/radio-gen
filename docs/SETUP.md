# Setting up from nothing

This guide takes an organization from a copy of this repository to its first
app. Allow about an hour. Words you do not know are in `GLOSSARY.md`.

**A caution.** The order of steps 4 to 7 for a brand-new setup was worked out
from the code. It has not yet been walked through from nothing by someone
outside the project. If a step does not behave as described, the message it
prints is the thing to trust.

You need: a GitHub account that owns your copy of this repository, a
Cloudflare account, and for step 2 only, one computer with Java 17.

**Where settings live.** GitHub keeps two kinds of setting for a repository,
under *Settings, Secrets and variables, Actions*: **secrets** (hidden once
saved) and **variables** (visible). The tables below say which is which.
Nothing in these tables is ever written into a file in the repository.

## 1. Your copy of the repository

Make your own copy of this repository on GitHub and keep it **private**. Your
copy's build records include your approved lists and your finished apps, and
anyone who can see the repository can see those.

Every change merged into the main branch runs a compile check in the
**Actions** tab. A green result means both apps still build.

## 2. Create the signing key (once, ever)

```
keytool -genkeypair -v -keystore release.jks -alias release -keyalg RSA -keysize 4096 -validity 10000
```

**Keep this file and its passwords backed up offline, in two places.** Every
future update must be signed with this exact key. If it is lost, the apps have
to be removed and installed again on every tablet. Both apps use the same key.

Add four repository **secrets**:

| Secret | Value |
| --- | --- |
| `RADIO_KEYSTORE_BASE64` | The key file written as text: the output of `base64 -w0 release.jks` |
| `RADIO_KEYSTORE_PASSWORD` | The keystore password |
| `RADIO_KEY_ALIAS` | `release` (the alias given in the command above) |
| `RADIO_KEY_PASSWORD` | The key password |

## 3. Choose your names

Three names on Cloudflare and two app IDs belong to your organization. Choose
them once and save them as repository **variables**. They are never written
into the code.

| Variable | What it names | Example |
| --- | --- | --- |
| `BUILDER_WORKER_NAME` | The builder website on Cloudflare | `city-radio-builder` |
| `RELAY_WORKER_NAME` | The podcast relay on Cloudflare | `city-podcast-relay` |
| `R2_BUCKET_NAME` | The storage bucket | `city-radio-builds` |
| `RADIO_APP_ID` | The radio app's ID on devices | `org.example.city.radio` |
| `PODCAST_APP_ID` | The podcast app's ID on devices | `org.example.city.podcasts` |
| `RADIO_APP_NAME` (optional) | The name offered by default when building a radio app | `City Radio` |
| `PODCAST_APP_NAME` (optional) | The name offered by default when building a podcast app | `City Podcasts` |

Worker and bucket names use small letters, digits and dashes. An app ID is
written like a reversed web address, in small letters, and is normally based
on a web address your organization owns.

**These names are permanent in practice.** Changing a Worker name creates a
new, separate website at a new address. Changing an app ID creates a second
app that cannot update the first. Both workflows refuse to run when a required
name is missing, so a forgotten setting stops safely.

## 4. Let GitHub publish to Cloudflare

Create a Cloudflare R2 bucket with the name you chose for `R2_BUCKET_NAME`. It
can be created in the Cloudflare dashboard, or from the `worker` folder with
`npx wrangler r2 bucket create <name>`.

| Kind | Name | Value |
| --- | --- | --- |
| Secret | `CLOUDFLARE_API_TOKEN` | Cloudflare dashboard, *My Profile, API Tokens, Create Token*, template **Edit Cloudflare Workers**, limited to your account |
| Secret | `CLOUDFLARE_ACCOUNT_ID` | Cloudflare dashboard, *Workers & Pages*, the Account ID shown at the side |
| Secret | `RADIO_CI_SECRET` | A random value of 32 or more characters. The build and the website both use it to recognize each other |
| Variable | `ACCESS_TEAM_DOMAIN` | Your Cloudflare Zero Trust team domain, `<team>.cloudflareaccess.com` |
| Variable | `ACCESS_AUD` | For now, the word `pending`. Step 6 replaces it |

## 5. Publish for the first time

In the repository's **Actions** tab run **Deploy Cloudflare Workers**. It
publishes the website and the podcast relay and prints their addresses.

At this point the website turns everyone away, because `ACCESS_AUD` is not
yet real. That is the safe state. Nothing is open.

Give the website two secrets of its own in Cloudflare's secret store, either
on the builder Worker's settings page in the Cloudflare dashboard or from the
`worker` folder with `npx wrangler secret put NAME`:

| Secret | Value |
| --- | --- |
| `CI_SECRET` | The same value as `RADIO_CI_SECRET` |
| `GITHUB_TOKEN` | On GitHub: *Settings, Developer settings, Fine-grained tokens*, new token. Repository access: **only your copy of this repository**. Permission: **Actions: Read and write** |

Add one more repository **secret**:

| Secret | Value |
| --- | --- |
| `RADIO_SERVICE_URL` | The website's address as printed above, with no slash at the end |

## 6. Put the website behind a sign-in

1. **A service token for the build.** In Cloudflare Zero Trust: *Access,
   Service credentials, Service Tokens, Create*, named `radio-builder-ci`.
   Copy the Client ID and Client Secret, which are shown once, into repository
   secrets `CF_ACCESS_CLIENT_ID` and `CF_ACCESS_CLIENT_SECRET`.
2. **Protect the website.** *Workers & Pages*, your builder Worker, *Access*,
   *Protect this Worker behind Access*, **All traffic**, with a policy that
   allows only the named people who may edit lists and build.
3. **Let the build in.** *Zero Trust, Access, Applications*, the website's
   application, *Policies*: add a policy with action **Service Auth** that
   includes **Service Token** `radio-builder-ci`. Copy the application's
   **AUD tag** from its overview.
4. Change the repository variable `ACCESS_AUD` from `pending` to the AUD tag.
5. Run **Deploy Cloudflare Workers** again.

The website now lets in the people named in the policy. It checks every
sign-in itself as well.

## 7. Podcasts

| Kind | Name | Value |
| --- | --- | --- |
| Secret | `PODCAST_RELAY_URL` | The relay's address as printed by the publish step, with no slash at the end |
| Secret | `PODCASTINDEX_KEY`, `PODCASTINDEX_SECRET` | Free keys from api.podcastindex.org, for directory search. Optional: without them shows are added by feed address or import |
| Secret | `PODCAST_RELAY_KEY` | Optional. The key the app shows the relay. When this is not set, the key is worked out from `RADIO_CI_SECRET` |

Run **Deploy Cloudflare Workers** once more after adding these.

Do **not** put the relay behind the sign-in. A tablet cannot sign in. The
relay checks the app's key instead, and serves only shows on the saved list.

## 8. First build

Open the website, add stations or shows, save, and build (`USING.md`).
