# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV


## Rewind Anytime

## Recordings


## Sports


## Other
- Seek thumbnails now work for downloaded movies and episodes (saved on the TV or a USB drive). Test: play a download, move through it and check the pictures appear over the seek bar; also try one in a network folder.
- Sports › League Networks: holding OK on a network opens its menu again (Watch full screen, other copies, pick a different channel, back to automatic). It used to clear the highlight and do nothing until Back.
- Sports top bar: My Sports, All Events and League Networks now stay put on the left; only the sport icons after them slide along, so those three buttons are never pushed off screen. Test: move right through all the sport icons and check the three stay visible.
- Guide: channel logos (names off) are a bit smaller, and the star, catch-up mark and quality badge sit in fixed spots so they line up on every row.
- Guide: the times stay hugged to the left like the old guide. A show that's already partway through stays cut off at the left edge instead of the guide sliding back to show where it started, so moving up and down no longer shifts the guide left and right. Test: hold Down through a long group, then go Right a few shows and hold Up/Down again; the time bar should not move sideways.
