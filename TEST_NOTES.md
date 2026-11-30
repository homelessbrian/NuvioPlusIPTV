# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Guide: recording a show no longer puts a red dot on the next show too. The "keep recording after" extra minutes ran into the next show, so it looked like that one was recording as well
- Playlist via add-on: its guide now fills in. It was asking for days two weeks back first and stopping before today. After updating, open the add-on playlist and tap Update now
- Guide file from the phone: Settings › Live TV › Add from phone › TV guide now has "Or send a guide file from this phone" (.xml or .xml.gz, up to 1 GB). It becomes a guide like a link would; sending a newer file with the same guide name replaces it. On another TV that synced the guide, it says to send the file there too
- Audio sync per channel: while watching, play bar ⚙ › Audio › Audio sync, ◀ ▶ in 50 ms steps (up to 5 seconds earlier or later); remembered for that channel on this TV, also for its catch-up, pause and recordings. Settings › Live TV › Playback › Picture & Sound shows how many channels have one and can reset them all. Please check the direction: "Sound later" should make the voices come later

- Channel filters (from bArKEr): guide ⚙ › Channel filters, just above All Live TV settings. Show only one language's channels, and/or only channels with (or without) real guide listings in the next 24 hours. Kept until you clear them and synced like other guide choices. While a filter is on, a small tag after the day above the channel list says the language (or "Filtered")
- Event channels with no listing (like "Event 3 - 8:00 PM ..."): the guide now fills in a block from the time in the channel name, marked "From channel name" (and "estimated end" when the end is a guess). The first open after updating reads saved guides once more in the background to pick up language titles
- Group duplicate channels (from bArKEr): many more copies of the same station now group into one row (e.g. "US| ESPN HD", "ESPN 60fps" and "ESPN USA"), while ESPN2, ESPNU, ESPN+, local and East/West feeds stay separate

## Rewind Anytime

## Recordings
- Skip commercials is now a pop-up like YouTube's "Skip ad": it appears bottom right during a marked break, already highlighted, so just press OK to skip (it's no longer a button in the play bar). It hides while the play bar is open; Back closes the bar and it's highlighted again
- The three commercial settings in Live TV › Recordings are now marked (BETA)
- Recorded tab: single recordings now line up with show folders next to them (the poster, title and text sat a little higher than the folders)

## Sports
- Tidier top bar: the pages keep their names on the left (My Sports, All Events, Tables, League Networks), then your sports. Hide Scores, Multiview and Follow Teams & Leagues are now small round buttons on the right that show their name while highlighted, the clock is plain text in the corner, the live count is a small red number on All Events, and the big "Sports" title is gone to make room

- Sports game page (from bArKEr): a Recheck button next to Sort channels for upcoming and live games re-tests only the streams that failed or weren't checked yet; it waits while something plays or records

## Other
- On Demand playlist menu: playlists are now listed in your own playlist order (as in Settings and Live TV)
- Tidy View: new Popular Movies, Popular Series, Top Rated Movies and Top Rated Series rows under Trending (your own copies, in TMDB's order). They appear a few seconds after the first open and update by themselves
- Tidy View: hold OK on a genre or director (also Other and Adult) and choose Hide to take it off the page. The settings button (top right) now starts with a Tidy View part while Tidy View is on: a switch for each part (Trending, Popular, Top Rated, Genres, Directors) and the list of what you hid, where OK shows it again. Saved per profile and synced with your favorites. Reset to Default there also turns everything back on
- Tidy View, first time only: instead of a half-sorted page (only "Other" and "Adult"), the page now waits a little while titles are sorted into genres and, if it takes longer, shows a "Sorting into genres…" card (and "Finding directors…") that turns into the real genres/directors by itself


