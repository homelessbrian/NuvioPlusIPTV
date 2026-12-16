# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- The Modern look is now the only look, in every build: the Modern Interface switch is gone from Settings › Live TV › Guide. Interface size, Full screen info bar, Country flags, Group icons and Open Live TV on tab now always show.
- Settings cleanup: Guide Size is gone (Interface size does that job; a TV that had picked a guide size and never an Interface size keeps that size). Guide Darkness and the "Search from the Guide / On Demand shows" switches are gone too (the Modern guide and search tabs replace them). Overlay mode now follows Interface size only.
- Profiles & Sync no longer lists old settings that did nothing (Developer tools, Compact rows, TV home screen rows, Solid highlight, Start on Live TV, Show Live TV in search, Everything includes movies & shows, Live TV row above Continue Watching) or the removed ones above. Saved values stay, so old backups still restore.
- Modern look: the round Search button in Live TV's top bar is gone (it did the same as Search at the top of the group list, which stays). Search in the ⚙ menu still opens the full search.
- Search in the guide (the round Search button and Search at the top of the group list, classic and modern look) now filters the guide down to the channels that match, like the phone app. Typing a show's name also finds the channels showing it now or in the next day (they come after channels whose name matches, a moment later). "No channels match" only shows once the show search is done too (never just before shows turn up). With no matches it says No channels match "…" (with what you typed). Search in the ⚙ menu and the remote's Search button still open the full search.

## Rewind Anytime

## Recordings


## Sports
- Modern look: Game Autoplay (Settings › Sports › Watching) now works. With it on, OK on a live game plays it full screen on the channel it picks; if it can't pick one, the game page opens. Sports card design always shows in Sports settings.
- Modern look: Sports rows (games, leagues, highlights) now scroll like Nuvio's Home rows: the highlighted card stays in the first spot and the row slides under it.
- Modern look: game rows in Sports keep the highlighted game in the first spot right to the last game; empty space shows on the right instead of earlier games sliding back in (also when My Sports opens a row on the game that's on now or next).
- Unfollowing a league (like WWE) no longer comes back after syncing: what you follow in Sports now syncs one item at a time, so another device's older list or an unrelated Sports change can't bring back something you removed
- Modern look: My Sports team and league rows keep played games out of sight on the left. Small fading arrows at the left edge show there are earlier games (press Left to go back to them), and the last result shows as a small pill next to the row's name.
- Modern look: League Networks moved out of the sports icons in the Sports top bar; it now sits next to All Events and always shows its name.
- Modern look: the short dividing lines in the Sports top bar are gone (they jumped around as buttons opened and closed).
- Modern look: playing a regular show from the guide and then opening Sports, the Now playing box was empty. It now shows the channel, the show on now and its times (or the catch-up show), on My Sports and in the side panel.
- Modern look: on a game page, the buttons at the top (Record, Score alerts, Pin score, Follow…) are now small round icons that show their name only when highlighted, and the tabs below (Channels, Overview, Table, Info, Top Players, Win Chance…) each have an icon.
- Modern look: the pop-ups that still had the old look now match the Modern side panels and dialogs — the player's More panel and its Audio, Subtitles, Sleep timer, Screen size, Stream info and Record pages (live channels, recordings and catch-up), plus the menus and dialogs built the same way (guide/channel menus, recording, reminder, Sports and On Demand pop-ups): Modern dark card, lighter highlight with the accent outline, accent switches. Menus over the video still follow Bar darkness.

## Other
