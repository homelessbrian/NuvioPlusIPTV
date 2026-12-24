# Private test build notes

<!--
Private test notes: what's changed on dev since the last private test build (Build Private Test
App). Every change gets the same line here AND in TEST_NOTES.md. When the "What changed" box is
left empty, the private test build uses this list (headings with nothing under them are left out)
and then removes the lines it used, so the next one only shows what's new since. Typing in the box
uses the box instead and leaves this file alone.
-->

## Live TV
- Live TV shows your Favorites (or the group it opens on) right away more often, while the full channel list loads behind it: also when favorites come from hidden groups, after a playlist update, and when the app was still running in the background (Discord #286). To test with a big playlist: open Live TV on Favorites after a full restart, after Update now followed by a restart, and after leaving and reopening the app; hidden channels must stay hidden, and the highlight must stay on the same channel when the full list arrives. The report has a new "Live TV opened" line near the top with the timing.
- 24/7 channels whose guide only lists episode names ("S4.E26 · The Maid" on "24/7: My Wife and Kids") now show the show's poster instead of another title with the episode's name, and Find & Stream opens the show (Discord #281). On other channels, a title that starts with an episode number uses the guide's own picture. To test: a 24/7 show channel, a 24/7 actor or movie channel (each film keeps its own poster), and the play bar, guide, overlay and search.
- MPEG-2 channels (HDHomeRun and other antenna tuners) on Amlogic boxes: the app no longer copies the screen to check for a frozen picture, a possible cause of the green/pink picture and box restart (Discord #226). To test on an Onn 4K Pro or Fire TV Cube 3: a 1080i and a 480i channel, in the preview and in full screen, for a few minutes each.
- "Open Live TV On" works again: with Favorites or Default group picked, Live TV opens there every time, not on the last group (Discord #255). To test: each choice on the Guide and Channels tabs, with and without a channel playing, right after the app starts, and Back from full screen (stays on the channel you watched).

## Rewind Anytime

## Recordings
- Removing or changing the network folder no longer freezes the app when the computer or drive isn't answering. To test: turn the drive off while a recording is waiting to copy, then press Remove.

## Sports
- Pick Your Teams lists every league again, including the ones without teams: Boxing, MotoGP, Darts, Snooker, WWE, AEW, Cricket, Formula E and more (Discord #254, #256). Leagues you already follow show up by themselves. Holding OK on a league in Edit League List can now follow it, and Follow a name, Exclude titles and the choice between scheduled events and TV guide listings are back. To test: Racing, Fighting, Darts and Snooker in Pick Your Teams, follow and unfollow Boxing from both pages, add and remove a name and an excluded title, and check that the highlight comes back after each pop-up.

## Other
