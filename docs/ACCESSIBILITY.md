# Accessibility

Both apps and the builder website aim to meet **WCAG 2.2, level AA**, and
Android's accessibility guidance. This page says how, and how to check. Words
you do not know are in `GLOSSARY.md`.

**Status.** The features below are built in. Whether the tablet checks on
this page have been carried out for a given release is not recorded in this
repository. No outside audit has been done.

## What the apps do

The numbers in brackets are the WCAG requirements each line answers.

| What | How the apps meet it |
| --- | --- |
| Contrast (1.4.3, 1.4.11) | One fixed dark set of colors. All text is at least 5.5 to 1 against its background. Borders and slider tracks are at least 3 to 1. Every measurement is listed in each app's `ui/Theme.kt`. |
| Readable type | Atkinson Hyperlegible, a typeface designed by the Braille Institute, packed into the apps. All text sizes follow the tablet's font size setting. |
| Larger text (1.4.4, 1.4.10) | Rows grow with their text, long names wrap, and panels scroll instead of cutting text off. |
| Orientation (1.3.4) | Both apps work upright and sideways and follow the tablet. |
| Touch targets (2.5.8) | Every control is at least 48 units across. The main play button is 96 to 104. |
| Screen readers (4.1.2) | Every control is a real button, tab or slider with a spoken name and state. Decorative pictures are hidden from the screen reader. |
| Status messages (4.1.3) | Result counts and player status (connecting, playing, paused or stopped, errors) are announced without moving focus. |
| Not by color alone (1.4.1) | The current station says "On now". The chosen filter is bold with a bar or dot. An episode's state is written out. |
| Labels (3.3.2) | The search box has a visible label that stays while typing. |
| Language of parts (3.1.2) | Spanish station names are marked so the screen reader pronounces them in Spanish. |

## What the website does

Headings in order. A label on every field. A "skip to content" link.
Messages and results announced to screen readers. After removing an item,
keyboard focus moves to the next item. A light and a dark set of colors that
follows the visitor's device.

## Where these features live in the code

In the screen files (`RadioScreen.kt`, `PodcastScreen.kt`) they appear as
`semantics`, `contentDescription`, `stateDescription`, `liveRegion`,
`heading`, and minimum sizes of 48. Removing one does not change how the screen
looks, so the loss is easy to miss. They are marked
`NEVER CHANGE WITHOUT REVIEW`.

## Check before each release

On a tablet, about ten minutes.

1. Turn the screen reader (TalkBack) on. Swipe through the whole screen, both
   upright and sideways. Every item should say what it is. Nothing should say
   "unlabeled".
2. Set the tablet's font size to its largest. Nothing is cut off and
   everything can still be reached.
3. Play, stop, and choose something that will not play. The screen reader
   announces "Connecting", then the result.
4. Use a keyboard or a switch device. Every control can be reached, in a
   sensible order.

## Checking contrast

Do this before changing any color in `ui/Theme.kt`.

1. Put the text color and its background color into a contrast checker, such
   as the one at webaim.org.
2. Text needs at least **4.5 to 1**. Borders, slider tracks and other
   non-text parts need at least **3 to 1**.
3. Check the color against the **lightest** background it is ever shown on.
   In these apps that is the "Selected" color.
4. Update the table at the top of `Theme.kt` with the new measurement.

## Known gaps

- Video in the podcast app has no captions unless the publisher has put them
  into the picture itself. Podcast feeds can carry transcripts. Showing them
  is not built.
- The interface is in English only.
