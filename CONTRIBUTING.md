# Contributing

Thank you for helping. Words you do not know are in `docs/GLOSSARY.md`.

Changes are proposed as pull requests. A maintainer reads every one before it
is merged. Security problems are reported differently: see `SECURITY.md`.

## What every change must do

1. **Explain itself to a non-engineer.** Every new file begins with the
   header box used throughout this repository:
   - `FILE`, the copyright line, the license line and `STATUS`
   - **What is this file?**
   - **Why does it exist?**
   - **What happens if it is removed or broken?**
   - **Works with** and **Never change without review**, where they apply

   Every part inside a file has a `WHAT:` note, with `WHY:` and `HOW:` where
   they help. Write for an IT generalist. Define any new technical word in
   `docs/GLOSSARY.md`. Any existing file shows the pattern.
2. **Keep the comments true.** If you change what code does, change its notes
   in the same pull request.
3. **Say what has been run.** Set the `STATUS` line honestly. "Written.
   Compiles. Not yet run on a tablet." is a perfectly good status.
4. **Use neutral language.** Do not describe the setting or the people the
   apps are deployed for, in code, comments, documents or commit messages.
   Run `bash tools/check-language.sh` with your word list in place. It must end with `PASS`. Maintainers run it again with their own list before merging.
5. **Keep it accessible.** Screens must keep meeting WCAG 2.2 level AA. Do
   not remove screen-reader names, announcements or minimum sizes. See
   `docs/ACCESSIBILITY.md`.
6. **Add no secrets and no names that belong to one organization.** Keys,
   passwords, tokens, addresses and app IDs are settings
   (`docs/SETUP.md`).
7. **Pass the compile check.** It runs by itself on every pull request.

## Changes that need extra care

- **Parts marked `NEVER CHANGE WITHOUT REVIEW`.** Say in the pull request
  which one you touched and why. `docs/DESIGN.md` explains what they protect.
- **A new library.** Every library adds code nobody here wrote. Say why it is
  needed, and update `THIRD-PARTY-NOTICES.md` and `licenses/LIBRARIES.txt`.
  Libraries must have a license that allows this software to stay under the
  BSD 3-Clause License.
- **Anything that makes an app reach more of the network,** or accept input
  it did not accept before. Expect questions.

## What will not be accepted

- Advertising, tracking or analytics of any kind.
- Anything that sends listening history off the device.
- A way to add stations or shows from inside an app.

## Your contribution's license

By opening a pull request you agree that your contribution is released under
this repository's license, the BSD 3-Clause License (see `LICENSE`), and that
you have the right to contribute it.
