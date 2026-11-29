# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Group duplicate channels (Settings › Live TV › Groups, off by default): one row per station in the guide and overlay when several playlists carry it; the other copies stay in Backups and are checked one at a time when idle
- Multiview: the pane with sound no longer looks darker

## Rewind Anytime

## Recordings
- In a show's folder, each episode shows its name first with the season and episode number smaller after it (name from the guide, else from TMDB)
- Recordings of the same show go in one folder even when the guide added a part to one title ("South Park - City Endings" with "South Park"), when both matched the same show
- Recordings missing a description now get the guide's one when the guide's end time had moved, are checked against the guide again when Recordings opens, and can find TMDB's by the episode's name when the guide gave no season/episode number
- Auto-skip commercials in finished recordings (Settings › Live TV › Recordings, off by default): the TV finds the breaks itself when idle and jumps over them; rewind to watch one. Optional Skip commercials button, and Detect commercial breaks in a recording's menu for older ones

## Sports
- Game page channel list redesigned: compact rows with the full channel name (tags like "UK:" or "VIP:" now sit in small text with the playlist), picture quality as small 4K / FHD / HD / SD badges plus 50/60 fps (solid = measured, dashed = guessed), a BEST tag on the best working channel, one "7 of 8 working" line above the list instead of a status on every row (only problems show on a row), and the Sort channels and region buttons now the same size
- New game panel while watching a live game full screen (play bar's Game button, the goal pop-up, or OK on the watched game in the Games list): live table (as if every game ended now, with places moved), events (goals, cards, subs), stats, line-ups, top players. Video keeps playing; Back closes it
- Goal pop-up when the game you're watching scores, with where the team now sits in the live table; switch in Settings › Sports › Watching
- Channel checks remembered for an hour (switching games or reopening Sports doesn't check again), and read far less data per channel
- A feed that failed and switched to a backup moves to the bottom and shows Unavailable, until it plays again
- Events in the game panel and on the game page for every sport (hockey, basketball, baseball too), with injuries and tactical changes in football
- Your remote: new Open game panel action for the Live TV screen

## Other
- Remote buttons is now its own section in Settings (no longer under Live TV › Setup): tabs for each screen, every button's Press and Hold side by side, OK on one to pick a new action (saves straight away with Undo; asks only if a feature would lose its last button), Use on every screen where it works
- App buttons (Netflix, YouTube, music…): if one opens its app while Remote buttons is listening, Nuvio offers to turn on the Nuvio button helper in Android's Accessibility settings, then listens again; with it on, those buttons can do things in Nuvio and still open their apps everywhere else. Settings › Remote buttons › More › App buttons
- On Demand: playlist button in the top bar (when 2+ playlists have movies or series) to show one playlist or all; saved per profile, hidden playlists listed dimmed
- Downloads page redone like Recordings: downloading-now strip with Cancel, Movies / Series / Queue tabs, a folder per show with its episodes (name first, number after), space left in the download folder
- On Demand: Tidy View switch in the top bar (saved per profile): Trending Movies and Trending Series rows (up to 200 of your titles each, in TMDB's trending order this week), then a Genres collection (Movies / Series buttons inside a genre) and a Directors collection (TMDB photo and name; a director shows once you have 2+ of their films; the list is worked out in the background the first time)
- Tidy View: an Other folder at the end of Genres for titles in none of the genres shown; genre names in the app's language (from TMDB)
- On Demand translated into every app language: the page, Tidy View, See all, Manage VOD Groups, the title dialog and the Downloads page (including download problems)
- Download movies and episodes from Home and Continue Watching (poster and Continue Watching menus); they go in the Downloads page's Movies / Series like On Demand ones

