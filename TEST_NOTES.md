# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV

- DRM channels from playlists added before the update now play (each playlist is read once more after updating); quoted User-Agent lines are read correctly
- Large playlists use less memory when the guide loads at startup (fewer crashes on low-memory boxes)
- Backups now find copies of a channel even when playlists space its name differently (e.g. "itv1" and "itv 1"); also used for series recording backup channels
- Multiview opened from the play bar while watching a game's add-on stream keeps that stream playing in the first pane (it used to stop and leave the panes empty)

## Rewind Anytime

## Recordings

- A recording that finishes after dropping out of the list is saved as finished (no longer shows as failed on the next start); a recording deleted while it records stays deleted

## Sports

- Multiview and Sports: what's picked or playing in a pane is now filled with your theme colour, so the remote's outline highlight no longer looks the same (Multiview tabs and sport chips, games in panes, the game list while watching, Follow picker, Tables league buttons)

## Other

- Updated to Nuvio 1.2.0-beta.6: rebuilt Trakt sync, library badge on Home cards, descriptions on premiere cards, "Play without audio" when a stream's audio can't play, subtitle fixes (right-to-left languages, line spacing), lighter blur, and several crash fixes
- Smoother start: Live TV's saved channels and guide load just after Home appears (straight away when you open Live TV, Sports or a Home Live TV row), and Sports reads the other leagues' saved scores only when they're needed or a few minutes later
- Opening the app while a movie or episode plays no longer re-reads an out-of-date channel list or guide until it ends (stops the video stalling)
- Home: hold OK on an On Demand card for "Remove from Home", or "Remove from Continue Watching" on Continue Watching On Demand
- Uses less memory: when memory gets nearly full or the app leaves the screen, guide hours for channels not on screen and some stored pictures are let go (they load again when needed); channels you've renamed or renumbered no longer make the app keep two copies of every channel
- Favorites and your own groups follow Name (A–Z) / Number sort again; once you move a channel in one by hand (Move up/down or Reorder channels, now offered there with any sort), that list keeps your order. Picking a sort again in Settings puts them back on it
- Hold OK on Favorites or one of your own groups: new "Sort by name (A–Z)" puts that list in A–Z order (you can still move channels afterwards)
