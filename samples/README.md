# Sample lists

Small example lists in each format the builder accepts. Words you do not know
are in `../docs/GLOSSARY.md`.

These files cannot carry notes of their own. A note inside a list file would
be read as part of the list. So each is explained here.

| File | What it is |
| --- | --- |
| `stations.csv` | A station list as CSV, showing every column heading. |
| `example.m3u` | A station list as an M3U playlist. |
| `example.pls` | A station list as a PLS playlist. |
| `radio-browser-ids.txt` | A station list as Radio Browser IDs, one per line. |
| `podcasts.csv` | A podcast list as CSV. |

## What they are for

1. **The compile check.** Whenever the apps' code changes, the cloud build
   compiles both apps against `stations.csv`, `example.pls`, `example.m3u` and
   `podcasts.csv`, without contacting the stations or feeds. This only
   confirms the code still builds.
2. **Examples.** They show the layout a list file should have. The column
   headings are explained in `../docs/USING.md`.

## What they are not

They are not the approved lists. The approved lists are the ones saved on the
builder website. No app released to tablets is built from these files.

The stations and shows named here are public ones chosen as working examples.
Their names and streams belong to their owners.
