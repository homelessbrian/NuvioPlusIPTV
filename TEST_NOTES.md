# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Guide posters and Find & stream pick the right movie when two have the same name: the listing's description now counts for more than which one is more famous, and each movie gets its own poster instead of every airing sharing the first one found
- Guide: hold OK on a show → Fix match to pick the right show or movie yourself; the poster, the info panel and Find & stream then use it on every channel (the same pick as Recordings' Fix match)
- Modern Interface: Multiview's channel and game picker and its top bar have the new look (Live TV / Sports tabs, "Playing in pane N" rows, game rows with the best stream and score); the remote works as before and the panes are unchanged
- Modern Interface: overlay mode has the new look (channel and details cards over the video, poster, PLAYING and recording marks), and Right on a channel now goes to Watch now / Record / From the start / Backups / Find in Nuvio buttons, with Down for the full schedule
- Modern Interface: the live game panel over the video has the new card look (team-colour score band, tab pills, goal/sub/injury chips) and says the video keeps playing
- Modern Interface: the Backups list (Right twice in full screen) has the new card look, with a PLAYING NOW tag, quality badges, and an Edit order pill that opens Channel Order
- Xtream logins can have backup servers: if the main address is down, the next one is used automatically
- Xtream playlists can use a tidier channel list from an M3U link (playlist menu › Channel lineup), while still playing through Xtream
- Leaving Multiview now plays the big pane full screen instead of dropping you at the guide with nothing playing; Make primary swaps a small pane into the big one
- Big playlists open faster and use less memory; on small TVs the guide loads listings as you scroll instead of all at once
- Guide startup only looks up the channels you've set guide priorities for
- Changing channels now gets priority over background work, so tuning feels quicker
- Full screen starts straight from the channel you were last on
- A stalled reconnect no longer hangs; it keeps retrying properly
- Backup channel switching waits for the new channel's own picture before deciding it works
- A channel only remembers a format switch (HLS/TS) once it actually starts playing
- Reloading an add-on channel list gets a fresh link from the add-on
- Adaptive Live TV Buffer now works on channels with no sound
- Custom groups no longer disappear from the Home row when they have listings
- Group menus in the guide no longer get cut off at the bottom
- Multiview: a pane that fails to start late now shows the error in that pane only
- Modern Interface (test builds only, thanks CiroHoodLove): an optional new look for Live TV and Sports, off by default (Settings > Live TV > Guide Layout > Look). Still in progress: some screens keep the classic look for now
- Modern Interface: team logos now come only from ESPN and TheSportsDB; no big logo download and no fan logo sites
- Modern Interface: team logos, event posters (UFC, F1, golf...) and extra league tables now load through our own service with the full TheSportsDB access, instead of the shared demo key that often ran out
- Modern Interface: animations adjust to the TV automatically (lighter on low-memory boxes); fewer style options: two game card designs and two full screen info bar styles
- Modern Interface: new full screen play bar with every classic feature plus one-press Channels, TV Guide, Favorite, audio language and Record buttons; show posters are back (play bar, overlay, guide info card, 24/7 channels, recordings) and follow the Poster switch; Quick Channels stay hidden under the bar until Down; Up to seek: move a marker with a preview card, OK jumps there, Back stays; when behind live it says how far and has a Go live button, with "Paused" in the corner
- Modern Interface: the More menu, subtitles, audio sync and stream info now use the new look; highlights and trailers use the same play bar (with their Quality choice); Quick Channels and the seek preview (with its picture) match the new design; the guide has a big info panel at the top with the show's poster and the playing channel beside it
- Modern Interface: new game page with tabs (Channels, Overview, Form, Table, Info, plus Players and Win Chance when there are any); channels listed under their playlists with quality badges and stream checks, a Sort · Recheck button, and every classic button (Score alerts, Auto-switch, Pin score, Record, From the start, Follow, Fix channel); finished games show Watch it again with catch-up, replays, highlights and your own recording, and suggest Nuvio Live Sports to people who don't have it
- Modern Interface: new Pick Your Teams page (sports on the left, leagues across the top, teams below) with everything you follow in one place and teams suggested from your leagues; Edit League List (hold OK on All Events) turns leagues on and off with switches, and holding OK on a league moves it, so Sports lists your leagues in your order
- Modern Interface: Sports top bar as in the design: Tables, Hide Scores, Multiview, Follow and a Sports settings gear as round buttons with the clock beside them; new League Networks page with each league's channel, what's on now and next, and the video window (hold OK for other copies or to pick a channel)
- Modern Interface: My Sports has a big card at the top for the game you're on (score, scorers, where it's on) with its league table beside it, your teams shaded; your leagues and Follow more moved under the games
- Multiview opened with channels already picked no longer starts with empty panes on some TVs (thanks bArKEr)
- Going back to Multiview finds your channels again reliably (thanks bArKEr)
- If a guide download gets cut off partway, the guide you already had is kept instead of losing listings (thanks bArKEr)
- Guide updates and matching use less memory and finish faster on big guides; scrolling the guide reuses listings it already has (thanks bArKEr)
- Long show descriptions in the guide preview now show every line, also on TVs with animations turned off (thanks bArKEr)
- New Detailed Rows option (Settings › Live TV › Guide Layout, next to Two-Line Channel Names): event channels like "ESPN+ 12: Lakers vs Celtics" show the matchup on top with the channel name and number under it (thanks dwk001)
- Scrolling the guide loads listings only for the rows around you, and the guide fills in nearby listings while you watch (not on low-memory TVs) (thanks dwk001)


## Rewind Anytime
- Works with HLS links that don't end in .m3u8
- Full screen with Rewind on starts with a single download instead of two

## Recordings
- Modern Interface: Recordings has the new look: tabs and a labelled "Recording settings" button on top, a Recording now strip, and on Recorded a list of shows with the highlighted show's episodes beside it (OK or Right moves across, hold OK on a show opens its full page). Scheduled and Series keep their lists


## Sports
- Modern Interface: the new Sports pages (game page, My Sports, top bar, live game panel) now work with the latest Sports speed-ups
- Team names written with dots, like "N.E.C." or "A.C. Milan", now match their usual spelling, so those games find their channels and show up when you search by name
- Channel checks refresh after the VPN changes how traffic is routed
- Channel checks pick up again once there's room to preview
- Faster, lighter channel matching for games
- Finding channels for games uses less memory when game times overlap (thanks bArKEr)
- No goal pop-ups or scoring alerts for the game you're already watching; alerts from your other games still come through (thanks bArKEr)
- Sports pages open faster and scores update without redrawing the whole page; Back from a game returns to the card you were on (thanks dwk001)
- With Game Autoplay on, OK on a live game plays it full screen and hold OK opens game info; a game remembers the channel that worked last time (thanks dwk001)


## Other
- Much more of Live TV, Sports, Recordings, Multiview and their menus now shows in the TV's language instead of English
- Profiles & Sync › Choices for each setting: groups follow the Settings menu order, settings are listed A–Z under clearer headings, and a new "All settings in this group" row changes a whole group at once
- Modern Interface: Downloads has the new look: All / Movies / Series tabs, a Downloading strip, a labelled Download settings button, and a list of titles with the highlighted one's episodes beside it (OK or Right moves across, hold OK on a show opens its folder). Waiting and failed downloads now show in their title instead of on a Queue tab
- Modern Interface: On Demand with Tidy View on has the new look: a top bar with the playlist, Movies / Series / Downloads, Tidy View, search and a labelled On Demand settings button, then Trending, Popular and Top Rated rows, Genres tiles with title counts (Adult locked) and round Director pictures. Tidy View off, and a genre or director's own page, look as before (hero and trailers kept)
- Modern Interface: the Calendar has the new look: Agenda with a 7-day strip, Week and Month views, Shows / Movies / On Live TV / Games filters, a Calendar settings button and the clock. Recently aired, Airing today, Following and Hidden sit on a small row of tabs underneath. In Month view, OK on a day lists that day's entries
- Modern Interface: Fix match is a right-hand panel with a search box, year, All / Shows / Movies and poster rows (Current marked, Back to Automatic kept). A channel copy's options in the player's Backups list use the new menu, and the little status messages at the bottom use the new pill
- Modern Interface: when a playlist or guide update fails, the message appears as a card in the top right with a Retry button (it takes the highlight for about 10 seconds; Retry updates again). In the guide's Tools menu, Guide display now also holds Channel filters (Language, Provider listings, Clear filters) and an All Live TV settings row, and a small "Filtered · English" tag shows next to the Guide tab while a filter is on
- Modern Interface: search has tabs under the search box (Everything, Live TV, On Demand, Movies & series) and a gear button that opens Search settings: which tab a search from the guide / from On Demand opens on, whether Everything includes movies & shows, how Live TV results look, the order of results and the channel preview. Anyone who never touched this keeps what their old per-place switches searched (one place on = that tab, several = Everything)
- Modern Interface: a title from your provider that none of your add-ons know opens as a full page: the picture behind, title, plot, Play / Download / Fix Match, a "Playing from" button that lists your other copies of a movie, and for a series the seasons and episode cards along the bottom (OK plays an episode, hold OK downloads it). Choosing between copies when you press Play on a details page is now a right-hand list too
