# Private test build notes

<!--
Private test notes: what's changed on dev since the last private test build (Build Private Test
App). Every change goes here with its "To test" steps, AND in TEST_NOTES.md without them. When the "What changed" box is
left empty, the private test build uses this list (headings with nothing under them are left out)
and then removes the lines it used, so the next one only shows what's new since. Typing in the box
uses the box instead and leaves this file alone.
-->

## Live TV

## Rewind Anytime

## Recordings

## Sports

## Fixed
- A playlist that's turned off for a profile is no longer used for that profile's backup channels, in the Backups list, when a channel won't play, or for series recordings. Hidden channels and groups still show up as backups.
  - To test (#317): with the same channel in two playlists, turn one playlist off for a profile. On that profile its copy is gone from Backups and from a series' Backup Channels, and a failing channel never switches to it. Another profile still has it. A hidden channel or group in a playlist that's on still shows in Backups.

## NuTube and Music
- New NuTube play bar, laid out like YouTube's: like, dislike, subscribe, comments and save to playlist are now buttons on the bar, and quality, speed, audio and loop moved into its gear. The tops of the next videos peek out under the bar. It follows your Nuvio theme.
- In NuTube videos, Down now brings up the play bar (it used to open the side panel). Press Down again for the next videos.
  - To test: Down, Down, Up and Back on the bar; every button and every line in the gear; Description, Comments and Save to playlist close with one Back; like while signed out says to sign in; a live stream (Go live, Live chat); a theme other than White; a large Interface size.

## Settings
- The Usenet page and its first-time notice now say that logins sync, encrypted, with your playlists. To test: open Settings › Usenet and read the text under Search built-in indexers.
- Backup channel order (grouping, playlist, quality and heading order) now syncs under Behavior and options instead of Look and layout, like on the phone. To test: turn Look and layout off, change the backup order on one TV and check the other gets it.

## Other

## Thanks
