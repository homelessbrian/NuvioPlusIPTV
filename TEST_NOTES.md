# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Guide: moving Up and Down feels like the old guide again. The list stays still and only the highlight moves; it shifts straight away by a row only at the top or bottom of the screen, and the times no longer slide sideways as you go up and down.
- Guide: the progress lines under what's on now all end at the current-time line again, like the old guide (shows that started before the left edge had lines that were too long or too short).
- Assign EPG stays open after you pick (like the old panel), with Next channel / Previous channel at the top, so you can assign several channels in a row. Back closes it.
- Schedule a recording (channel menu) has Keyword Recording again, like the old dialog, and uses the app's 12/24-hour setting.
- The channel menu and the pages it opens (Schedule a recording, Copy to group, Show info, Past shows, PIN and confirm boxes) no longer have English-only text.
- More (⋯ on the play bar) is tidied as on the approved board: only what the bar doesn't already have (Audio, Favorite, Go live and Remind me are on the bar; Remind me shows in More only if you switch it off in Play bar layout). Renamed: Record…, Reload stream, Last channel, Add to Multiview. Screen size is a tile; Channel Order moved out (it's the Edit order button in the Backups list and in Settings); Settings is now All Live TV settings at the bottom; Hide channel is at the bottom and asks first.
- The pages inside More (Audio, Subtitles, Sleep timer, Record, Stream info, Screen size, Play bar layout, Quick Channels, Channel Order) have one heading with a line under it, one column and bigger text. Play bar layout no longer repeats Bar darkness, Quick Channels and Channel Order, and drops Group name (the Modern bar never showed it).
- The play bar's Backups button opens the same compact Backups card as ▶ twice (one line per copy, Edit order button).
- Every pop-up over the player and in Live TV, and More itself, now follows Interface size (Settings › Live TV › Look).
- Channel menu (hold OK on a channel): Assign EPG, Change logo and the other pages it opens now take the highlight (it used to stay on the guide behind them). Assign EPG has everything the old panel had again: one list of every guide's channels opening on the one in use, Search, Show channels from, Unassigned, Full scan and Unassign / Automatic, with what the channel uses now at the top. Change logo has Search, From phone, Its own, Sources, headings, and shows your playlists' and guides' logos right away while the libraries load.
- The Modern look is now the only look, in every build: the Modern Interface switch is gone from Settings › Live TV › Guide. Interface size, Full screen info bar, Country flags, Group icons and Open Live TV on tab now always show.
- Settings cleanup: Guide Size is gone (Interface size does that job; a TV that had picked a guide size and never an Interface size keeps that size). Guide Darkness and the "Search from the Guide / On Demand shows" switches are gone too (the Modern guide and search tabs replace them). Overlay mode now follows Interface size only.
- Profiles & Sync no longer lists old settings that did nothing (Developer tools, Compact rows, TV home screen rows, Solid highlight, Start on Live TV, Show Live TV in search, Everything includes movies & shows, Live TV row above Continue Watching) or the removed ones above. Saved values stay, so old backups still restore.

- Live TV, things the old guide had that the new one was missing: the Calendar bell (follow this show / put this movie on the Calendar) is back in a show's menu and the channel menu; Recently Watched has "Clear recently watched" (hold OK on the group) and "Remove from recently watched" (channel menu), and its order refreshes after you leave Live TV again; channels and categories have Move to the top / Move to the bottom, and Favorites and your own groups have Sort by name (A–Z).
- Live TV: Manage visibility and Pick favorites lists work like before again: Left = none, Right = all, and Back saves what you changed (it used to throw it away).
- Live TV: left alone for 2 minutes on the guide or channel list while something plays, it goes back to full screen (as the old guide did). With Group duplicate channels on, the highlighted channel's copies are checked quietly again so OK plays one that works.
- Live TV: an empty channel list says why again: still loading (a first import can take minutes), your Channel filters hide everything (and how to fix it), no playlists yet, or no search matches. "Open Live TV on" is also honoured right after the app starts.
- bArKEr's fixes: the Modern guide says "Loading guide channels…" instead of sitting blank while it opens, and the remote highlight lands on the Guide tab on a cold start (one Down press gets into the listings).
- bArKEr's fixes: holding Up in the Modern group list moves through every group instead of jumping to the top; Back from show search results keeps the groups list open on Search; the highlighted line in Modern menus now has a clear outline.
- bArKEr's fixes: long show titles in the guide slide once to show the end, pause, then go back (no endless loop); the Language and Provider filters in Live TV display are pick-from-a-list, and pressing quickly no longer brings back an older choice.
- bArKEr's fixes: Live TV no longer reopens on an empty Search group after a restart; Previous Channel stays in your custom group; "Has listings" keeps custom-group copies that have their own guide.
- bArKEr's fix: Stalker playlists whose portal sends an empty guide now try again with a shorter guide, keep the last good guide, and fill in missing listings for the rows on screen (slowly, one channel at a time).
- bArKEr's additions: Modern guide preview is bigger, with a new "Info panel artwork" switch (Guide tools › Live TV display › Guide) to hide the poster for an even bigger picture. New "Sports Hub Only" switch for a playlist (when adding it, or in Settings › Live TV › Playlists & Guides): its channels leave the guide, search and channel rows but Sports can still find and play them.
- bArKEr's low-memory work: on small TVs the guide now reads only the rows near the highlight, and browsing data is let go while a movie or episode plays. Also fixes Right straight after Pause, or Back from More, seeking by mistake.

## Rewind Anytime

## Recordings


## Sports
- Modern look: Game Autoplay (Settings › Sports › Watching) now works. With it on, OK on a live game plays it full screen on the channel it picks; if it can't pick one, the game page opens. Sports card design always shows in Sports settings.
- Modern look: playing a regular show from the guide and then opening Sports, the Now playing box was empty. It now shows the channel, the show on now and its times (or the catch-up show), on My Sports and in the side panel.
- Modern look: on a game page, the buttons at the top (Record, Score alerts, Pin score, Follow…) are now small round icons that show their name only when highlighted, and the tabs below (Channels, Overview, Table, Info, Top Players, Win Chance…) each have an icon.
- Modern look: the pop-ups that still had the old look now match the Modern side panels and dialogs — the player's More panel and its Audio, Subtitles, Sleep timer, Screen size, Stream info and Record pages (live channels, recordings and catch-up), plus the menus and dialogs built the same way (guide/channel menus, recording, reminder, Sports and On Demand pop-ups): Modern dark card, lighter highlight with the accent outline, accent switches. Menus over the video still follow Bar darkness.

- Modern look: the Backups list from the right side of the player (Right twice) is now a compact card just above the play bar instead of a full-height panel: one line per copy (name, quality, ▶ on the one playing), the highlighted copy opens up to show its playlist and what's on, Edit order is a small round button. Fits about twice as many copies.
- Sports: in Settings › Sports, "Arrange My Sports" opens the arrange list again and "Teams & leagues you follow" opens the follow page (both only opened Sports before). Back after watching a highlight or replay from a game page reopens that game page with the highlight on what you watched. The first time someone opens Sports with nothing followed, the follow page opens by itself again.
- Sports (Modern look): a finished game's page has "Watch live channel" again, for when the scores say it's over but it's still on (overtime, coverage running on): pick or search a channel and it plays full screen. The top bar says "Scores updated … ago" when scores stop updating, and "Finding channels…" while games are matched to your channels. Play/Pause on the remote pauses and resumes the little video window.
- Modern look: the last English-only text on the Sports top bar and league menus, the UFC pages, Record this game, the category PIN boxes, Highlights & Recaps and the league list is now translated into every language.
- Modern look: the remaining old-style pop-ups on On Demand and Downloads (sort, download question and quality, remove/cancel, Move To and the folder picker, reconnect drive, Manage groups' Save changes) and Channel Order opened from a game page now use the Modern dark card colours.
- bArKEr's fix: when ESPN refuses one league, only that league stops updating; the others (AHL, PWHL and so on) keep their scores, and the Sports-wide error no longer shows for one bad league.
- bArKEr's fix: My Sports shows one whole row under the spotlight (no slice of the row above).

## Other
- bArKEr's fixes: the loading screen shows straight away when the app opens and start-up work begins after it; TVs with up to 384 MB for the app now get the low-memory safeguards too; one Up press in a Home collection no longer skips rows; episodes with only a date stay "upcoming" until midnight where you are (no "New Episode" the night before).
- New (bArKEr): NuTube and Music sections, both off until turned on in Settings › Menu & Features. NuTube: video search, subscriptions, channels, playlists, live streams. Music: library, lyrics, playlists, queue, USB/WebDAV/Navidrome. Not translated yet.
- New (bArKEr): Modern Home can keep Live TV playing on the right while you browse, and OK on a Home channel can preview it (both off by default, with mute and timeout options).
- New (bArKEr): Settings › Integrations › Playback webhooks, to tell Home Assistant when a movie starts, pauses or hits the credits. Off by default, this TV only.
- Sync change (bArKEr): the "sync this" switches in Profiles & Sync now apply to your whole account, not just this TV, and a replaced OpenVPN profile now reaches your other devices. Test with two devices.
- Guide: channel logos are bigger (much bigger when channel names are off), and the quality badges (HD/FHD/4K) are no longer cut off at the end of the channel column.
- Seek thumbnails now work for downloaded movies and episodes (saved on the TV or a USB drive). Test: play a download, move through it and check the pictures appear over the seek bar; also try one in a network folder.
- Sports › League Networks: holding OK on a network opens its menu again (Watch full screen, other copies, pick a different channel, back to automatic). It used to clear the highlight and do nothing until Back.
- Sports top bar: My Sports, All Events and League Networks now stay put on the left; only the sport icons after them slide along, so those three buttons are never pushed off screen. Test: move right through all the sport icons and check the three stay visible.
