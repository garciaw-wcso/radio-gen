#!/usr/bin/env bash
# ==============================================================================
# FILE: tools/check-language.sh
# Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
# SPDX-License-Identifier: BSD-3-Clause
#
# WHAT IS THIS FILE?
#   A script that reads every file in this repository and reports any use of
#   the words on the word list. The list is private/language-word-list.txt
#   when that file exists, otherwise tools/language-word-list.txt.
#
# WHY DOES IT EXIST?
#   This repository's standards ask for neutral language in code, comments and
#   documents (README.md, "The standards this repository follows", number 3).
#   A person reviewing by eye will eventually miss something. This check does
#   not get tired. It began in another repository of the same authors,
#   with the parts that only applied there taken out.
#
# WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
#   Nothing in the apps or the website changes. The standard would then depend
#   on reviewers alone.
#
# WHAT IT DOES NOT CHECK:
#   - The word lists themselves.
#   - Files that are not text: the typeface files.
#   - worker/package-lock.json, which is written by a tool and lists other
#     people's library names.
#   - FONT-LICENSE-OFL.txt, LICENSE and licenses/APACHE-2.0.txt, which are
#     legal texts and must be kept word for word.
#   - Station names, show names and episode text. Those are not in this
#     repository. They come from the lists saved on the builder website.
#
# HOW TO RUN IT (from the top folder of this repository):
#   bash tools/check-language.sh
#   It prints each match with its file and line number. It ends with PASS when
#   there are none.
# ==============================================================================
set -euo pipefail
cd "$(dirname "$0")/.."

# WHAT: Choose the word list, then turn it into one search pattern.
# WHY:  An organization's own list is kept in the private folder when there is one. The
#       list in tools/ is empty in the shared code. With no entries there is nothing to
#       look for, and the check passes.
# HOW:  Drop the note lines (those starting with "#") and empty lines, then
#       join what is left with "|", which means "or" in a search pattern.
#       "\b" at the front means "at the start of a word".
list="tools/language-word-list.txt"
[ -f private/language-word-list.txt ] && list="private/language-word-list.txt"
words="$(grep -v '^#' "$list" | grep -v '^[[:space:]]*$' | paste -sd'|' || true)"
if [ -z "$words" ]; then
	echo "PASS: the word list ($list) has no entries, so there was nothing to look for."
	exit 0
fi
pattern="\\b($words)"

found=0

# WHAT: Check every file.
# HOW:  "git ls-files" lists the files this repository tracks, plus (with the
#       extra options) new files not yet saved. The files named in "WHAT IT
#       DOES NOT CHECK" above are skipped. "grep" is the standard tool for
#       finding lines that match a pattern: "-n" adds line numbers, "-i"
#       ignores capital letters, "-I" skips files that are not text.
while IFS= read -r file; do
	case "$file" in
		tools/language-word-list.txt | private/language-word-list.txt | worker/package-lock.json | FONT-LICENSE-OFL.txt | LICENSE | licenses/APACHE-2.0.txt | *.ttf) continue ;;
	esac
	[ -f "$file" ] || continue
	if grep -n -i -I -E "$pattern" "$file" > /tmp/language-matches.txt 2>/dev/null; then
		found=1
		while IFS= read -r match; do
			echo "$file:$match"
		done < /tmp/language-matches.txt
	fi
done < <(git ls-files --cached --others --exclude-standard)

if [ "$found" -eq 0 ]; then
	echo "PASS: no listed words were found."
else
	echo
	echo "FAIL: reword each line shown above, then run this check again."
	exit 1
fi
