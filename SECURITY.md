# Reporting a security problem

Words you do not know are in `docs/GLOSSARY.md`.

## Please report privately

If you find a way around one of the protections described in
`docs/DESIGN.md`, or any other security problem in this software, **do not
open a public issue or pull request about it.** A public report tells everyone
about the problem before anyone has had a chance to fix it.

Report it privately instead:

1. On this repository's page on GitHub, open the **Security** tab.
2. Choose **Report a vulnerability**.
3. Describe what you found, how to make it happen, and which version or
   commit you were looking at.

Only the maintainers can see a report made this way.

## What to expect

- This software is maintained by a small team alongside other work. There is
  no promised response time.
- A confirmed problem is fixed in this repository, and the fix is described
  once it is available.
- Reports made in good faith are welcome, and are credited if the reporter
  wishes.

## What is in scope

- The two Android apps (`app/`, `podcast/`).
- The builder website and the podcast relay (`worker/`).
- The generators and the build and publishing workflows.

## What is not in scope

- Any organization's own running copy of the website or relay, and any
  organization's tablets. This repository's maintainers do not operate them
  for others. Do not test against a system you do not have permission to
  test.
- What a station or podcast broadcasts.
- The services this software relies on (Cloudflare, GitHub, Radio Browser,
  the Podcast Index). Report problems in those to their operators.

## If you run this software yourself

Watch this repository for changes, and follow `docs/UPDATING.md` to take in
fixes. A fix reaches tablets only when you build and install a new version of
the app.
