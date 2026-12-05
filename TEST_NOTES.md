# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Highlights now mean the same thing everywhere in Live TV, Sports, On Demand and Recordings: the glowing ring always shows where your remote is, and the thing you've chosen (day, league, tab, option) is filled with your theme colour. The old Settings › Live TV › Highlight style choice (Solid/Outline) is gone — the ring is the highlight now
- Live TV no longer closes on some older, low-memory boxes (like Fire TV on Android 7) with a big playlist: the quick channel lookup now fits in small pieces of memory and falls back to a normal search instead of crashing (thanks bArKEr)
- Pause on streaming (HLS) channels: if the channel stops sending video while you're paused, it now stops trying after about 30 s (a minute and a half on portal channels), and when play reaches the end of what was saved it goes back to live with a message, instead of sitting there loading forever
- Pause on streaming (HLS) channels saves the quality you were watching instead of always the top one, so it keeps up on slower internet
- Rewinding all the way back to the oldest part of the pause buffer no longer stutters or stops as old parts are cleared
- Catch-up no longer gets stuck loading slowly on some providers until the app's data is cleared: one failed replay no longer switches a provider to its slower kind of link for good, and the app keeps trying the faster kind. Each playlist's menu in Settings has a new Catch-up format option (Automatic / Always HLS / Always TS), and switching Prefer HLS for Catch-Up on makes every playlist try HLS again

## Rewind Anytime

## Recordings
- Catch-up saves that fail because the drive is full, was removed or can't be written to now show why straight away, instead of disappearing and quietly trying again every half hour
- Recording optimization: the "Conversion cancelled; original kept" message no longer pops up when a recording is deleted (by you or by the keep-newest / auto-delete rules) with compression off, and finished compression messages show once instead of every time Recordings is opened
- Recordings row on Home: the top of the screen shows the show's full details (backdrop, logo, description, genres, rating); a recorded show's folder card now shows the show's description

## Sports
- Chosen day, league and sport chips now fill with your theme colour instead of white, so they match the rest of the app
- Score bar, game card, Game button and goal pop-ups now work on streams from sports add-ons (HighFly, Pengu…) and on channels with no guide when they're opened from a game; a guide-less channel opened from the guide also shows its game when Sports lists it under only one live game
- Sports scores should no longer fail for everyone in some countries with "Couldn't reach the scores service (HTTP 403…)": the app stopped pretending to be a web browser when asking ESPN, which ESPN had started refusing
- While watching a game: no more Scoring Alerts for the game you're already watching (other games' alerts still come); goal pop-ups only in sports where a score is a big moment (soccer, hockey, American football, baseball, rugby, lacrosse), not every basket; new Sports › Game Card on the Info Panel switch to hide the corner card while keeping the small score on the info bar

## Other
- New Settings › Profiles & Sync page (by bArKEr): pick, setting by setting, whether it's the same for all profiles or just this one, and whether it syncs to your other devices; copy only chosen settings to other profiles. Setup Sync's switches (Look and layout, Behavior and options…) now live there too, and each opens to show the single settings inside. Live TV › Setup Sync and the profile Copy Settings box have a shortcut to it. Every name on the page can now be translated
- Calendar now uses Nuvio's new Calendar look: Agenda (days down the left, that day's shows, movies and games across, with the big picture up top), Week, and Month (Nuvio's grid with small pictures on each day and the day's list on the right; dots show what's in your guide, recording or set to remind). Tabs, filters, games, movies and the hold-OK Live TV menu are all still there
- Calendar follows the same shows as Nuvio's own Calendar (your Trakt, Simkl and MDBList lists too, and shows you've put on hold or dropped are left out); shows TVmaze doesn't know (anime and more) now get their dates from your add-ons; Season and Series premieres use Nuvio's badges
- Calendar's Following tab shows every show followed for you as well as your bells, each marked with why (Watching, Library, Your lists); hold OK to ring the bell or take one off the Calendar
- Updated to Nuvio 1.2.0-beta.5 (everything new in Nuvio's own update comes along)
- Downloads: Move To (hold OK on a saved movie or episode) and Move All in a show's folder move downloads to another folder, USB stick or drive, with progress and Stop Moving; checks space and FAT32's 4 GB file limit first; downloads on a stick that isn't plugged in show "Not connected"
- Downloaded row on Home: the top of the screen now shows the movie or show's backdrop, logo, description and details like other rows
- Opening a show's folder from the Downloaded or Recordings row on Home: Back from the folder goes straight back to Home
- Downloads: shows downloaded from add-on sources now use the show's poster on their folder card (not a squeezed episode picture); downloads you already have fix themselves
- Favorites: a favorite channel stays in Favorites (and the Home Favorites row) when you hide its group; hidden channels and parental-locked groups still keep it out
