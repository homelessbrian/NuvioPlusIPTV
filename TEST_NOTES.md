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
- Recording optimization: the "Conversion cancelled; original kept" message no longer pops up when a recording is deleted (by you or by the keep-newest / auto-delete rules) with compression off, and finished compression messages show once instead of every time Recordings is opened
- Recordings row on Home: the top of the screen shows the show's full details (backdrop, logo, description, genres, rating); a recorded show's folder card now shows the show's description

## Sports
- Score bar, game card, Game button and goal pop-ups now work on streams from sports add-ons (HighFly, Pengu…) and on channels with no guide when they're opened from a game; a guide-less channel opened from the guide also shows its game when Sports lists it under only one live game

## Other
- Downloads: Move To (hold OK on a saved movie or episode) and Move All in a show's folder move downloads to another folder, USB stick or drive, with progress and Stop Moving; checks space and FAT32's 4 GB file limit first; downloads on a stick that isn't plugged in show "Not connected"
- Downloaded row on Home: the top of the screen now shows the movie or show's backdrop, logo, description and details like other rows
- Opening a show's folder from the Downloaded or Recordings row on Home: Back from the folder goes straight back to Home
- Downloads: shows downloaded from add-on sources now use the show's poster on their folder card (not a squeezed episode picture); downloads you already have fix themselves
