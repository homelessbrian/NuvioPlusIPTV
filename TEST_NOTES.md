# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Modern guide: holding Left on a catch-up channel goes back into earlier shows again (3 hours at a time, as far as its catch-up goes); a tap of Left still opens the groups
- Modern guide: shows marked "(New)", "New:" or "Live:" in their title now get NEW / LIVE tags (on the show and at the top of the guide) instead of the raw text, like the classic guide; channels with catch-up have the small catch-up mark next to their name
- Modern guide: holding Up on the first channel now reaches the tabs, Search and ⚙ again (a tap still goes round to the last channel); same on the Channels tab
- Modern guide: the groups are back on the left and work like the classic guide: Left on the first show (or Back from the channels) slides them in beside the guide, Up/Down shows each group as you pass it, OK or Right goes back to the channels, Search sits above the groups, hold OK for the group menu. The group tiles are the same shape and height as the guide's rows
- Modern guide and play bar: show descriptions are back (the guide's top shows as many lines as fit, the small top too)
- Modern guide: arrows and a date at the top (next to Guide) move the guide a day back or forward; the date jumps back to today. Today still shows at least the next six hours late at night
- Modern guide: hold OK on a show now also has Programme info (full description), Fix match, Cancel recording and Cancel reminder; closing the menu puts the highlight back on the show
- Modern Live TV with the preview off: OK on a channel opens it full screen, and nothing keeps playing behind the guide
- Guide: opens faster with very big channel lists, saves new guide data with less work, the Modern guide uses less memory while scrolling, and long show titles in the Classic guide scroll once and stop (no constant redrawing while idle)
- Backups list: copies of the same channel are found even when playlists name them differently (local channels' call letters, SportsNet versions, US package prefixes, NHL team channels); channels opened from a custom group find their backups too
- Adaptive Live TV Buffer: no longer stays slightly slow on low-memory TVs, and no longer keeps switching between normal and slow speed between video pieces

## Rewind Anytime

## Recordings
- A saved recording shows its own elapsed time and recording label in the player.


## Sports
- Modern Sports: the day row is back to its old width (it stops where the panel on the right starts), with the picked day in the middle
- Modern Sports: past days can be picked again
- Modern Sports: no dark band at the bottom when a background colour is picked
- Modern Sports: Back from a game (or league channel) opened full screen from Sports goes back to Sports, not the guide
- Modern Sports: Back from a game page puts the highlight back on the game card you opened
- Sports: a guide update no longer throws away every game-to-channel match, only the ones for times that changed

## Other
- Modern Downloads: a highlighted movie now shows a details card on the right (backdrop, logo, year, length, rating, genres, description, director, cast) with Play / Move To / Remove buttons, instead of one small row in a big empty box
- Modern On Demand: Movies and Series tabs stay in Tidy View, and Up from the first poster reaches the top bar
- Modern Downloads and Search: after playing something, the highlight comes back to the title or button you used
- Settings search finds Modern Interface; new Modern buttons have names for screen readers
- Modern guide: search, favorites, recents, groups, lock and fold-arrow icons show properly
