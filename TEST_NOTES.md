# Test build notes

<!--
Public Beta notes: what's changed on dev since the last public Beta (Release Beta to Users, once Stable/Beta
is in). Every change gets the same line here AND in PRIVATE_TEST_NOTES.md. When the "What changed"
box is left empty, the Beta uses this list (headings with nothing under them are left out) and then
removes the lines it used. Lines that went out in a Stable release (Release Stable to Users) are removed
too. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Live TV shows your Favorites (or the group it opens on) right away more often, while the full channel list loads behind it: also when favorites come from hidden groups, after a playlist update, and when the app was still running in the background (Discord #286). To test with a big playlist: open Live TV on Favorites after a full restart, after Update now followed by a restart, and after leaving and reopening the app; hidden channels must stay hidden, and the highlight must stay on the same channel when the full list arrives. The report has a new "Live TV opened" line near the top with the timing.
- 24/7 channels whose guide only lists episode names ("S4.E26 · The Maid" on "24/7: My Wife and Kids") now show the show's poster instead of another title with the episode's name, and Find & Stream opens the show (Discord #281). On other channels, a title that starts with an episode number uses the guide's own picture. To test: a 24/7 show channel, a 24/7 actor or movie channel (each film keeps its own poster), and the play bar, guide, overlay and search.
- MPEG-2 channels (HDHomeRun and other antenna tuners) on Amlogic boxes: the app no longer copies the screen to check for a frozen picture, a possible cause of the green/pink picture and box restart (Discord #226). To test on an Onn 4K Pro or Fire TV Cube 3: a 1080i and a 480i channel, in the preview and in full screen, for a few minutes each.
- "Open Live TV On" works again: with Favorites or Default group picked, Live TV opens there every time, not on the last group (Discord #255). To test: each choice on the Guide and Channels tabs, with and without a channel playing, right after the app starts, and Back from full screen (stays on the channel you watched).
- In Modern Guide layout, try 3 to 6 half-hour slots or keep Auto. Hide programme times in the grid to try two-line titles. Check the timeline after changing slots with channel badges off.
- In the Modern Guide, hide the favorite star and catch-up icon separately under Live TV display → Groups & channels → Channel rows. Check that long names gain space and that turning badges off in logo-only mode widens the programme grid without enlarging logos.
- The Modern Guide keeps ongoing programme titles visible as you scroll and leaves more room for channel names.
- When changing channel order, the remote skips unavailable arrows and keeps the highlight on the moved row.
- Multiview checks streams once when you return. The remote skips unavailable buttons. Open Layout from the top bar and press Back to return to that button.
- Seek thumbnails: blank dark pictures are replaced, and the picture now also shows while you press ◀ ▶ in Live TV, catch-up and recordings, with a short message when there isn't one. Please try movies, catch-up and a recording. The report now says why a picture is missing.
- The Modern Guide's video preview is a bit bigger and sits just above the times.
- A channel that keeps dropping within 30 seconds now counts its tries: it moves to a backup channel on the second, and stops after 8 with "stream unavailable" (OK tries again).
- Catch-up carries on from the same spot after a network error.
- Play and Pause buttons on the remote work with Rewind Anytime, and a short trip out of the app keeps your place in the pause buffer.
- Caption choices stay when a channel is renamed, and reminders show as set on copied channels.
- Playlists: a login or error page no longer replaces your channel list, and a badly written link no longer stops the list from loading.
- The guide keeps the episode number when the provider also sends an id, uses less memory with channels from several countries, and search no longer starts over every minute.
- Removing a profile on another device also clears its favorites, hidden groups and recents here.
- Reports hide usernames, passwords and keys everywhere, but still show the server and the kind of link.

## Rewind Anytime

## Recordings
- Removing or changing the network folder no longer freezes the app when the computer or drive isn't answering. To test: turn the drive off while a recording is waiting to copy, then press Remove.
- New recording schedules are saved before they are activated. Check that a scheduled recording survives an app restart and that a failed save shows a warning.
- Two shows back to back on one channel: the second now waits for the first to finish instead of being skipped. Please try it.
- Keep Forever recordings are never deleted automatically, and failed recordings no longer count toward Keep last.
- HLS recordings stop properly when storage runs out, and providers that send pieces of one big file now record correctly.
- Leaving the app keeps your place in a recording, also one that's still being made.
- Cancelling a recording is saved before its alarm is removed.

## Sports
- Pick Your Teams lists every league again, including the ones without teams: Boxing, MotoGP, Darts, Snooker, WWE, AEW, Cricket, Formula E and more (Discord #254, #256). Leagues you already follow show up by themselves. Holding OK on a league in Edit League List can now follow it, and Follow a name, Exclude titles and the choice between scheduled events and TV guide listings are back. To test: Racing, Fighting, Darts and Snooker in Pick Your Teams, follow and unfollow Boxing from both pages, add and remove a name and an excluded title, and check that the highlight comes back after each pop-up.
- In Modern All Events, press Down from Today to reach the games and Back from a game row to open the side menu.
- A manual channel search takes priority over an automatic scan for the same game.
- Open team selection or rearrange sports from Settings. Press Back and check that the highlight returns to the setting you opened.
- Sports skips add-on notices that say no streams are available and keeps looking for playable feeds.
- On a Modern game page, both scores fit beside the preview. Try a channel near the bottom of the list. The highlight should stay there while it plays.
- After unfollowing a team, check that you can keep moving through the list.
- My Sports: "Live and today" now shows only games that are live or start today, and is hidden when there are none. The row under it is now "Upcoming" and starts with the next days, so a game no longer shows in both rows. Please check both rows on a day with games and on a day without.
- An open game page follows the score, and looks for replays when the game ends.
- Automatic switching handles several games, and skips ones that are postponed or over.
- Games stay on screen when part of a score update fails.
- Table arrows start again for a new season, and removing followed teams keeps the highlight on the next one.
- College games are found on channels that use a school's short name, like "FDU at Indiana", and channels probably showing something else go last. Please check the channels for a few college and pro games.
- Opening a game from a link or the TV's home screen goes to that game instead of staying on Home. Please try it with your playlist on.

## Other
- Matching add-on requests now share movie and series details. Check that different sources still show the right details and that clearing metadata while a title loads keeps old replies out of the cache.
- TMDB episode details are reused for up to five seasons for 15 minutes. Browse six seasons, revisit the first and check that episode titles and descriptions match the selected season and language.
- Search reuses matching catalog requests. Press Done and check that the highlight moves to results for the latest search.
- Check D-pad navigation in the Guide, Search and player when the previous selection is unavailable.
- Home updates IPTV Continue Watching without reloading other rows. Switch episodes, return to Home and check that the latest episode resumes. Scroll through a long movie row and check that your place is kept as progress changes.
- NuTube and Music can now refresh a stream once if its link has expired before playback starts or a gateway error interrupts playback. Check that playback resumes at the same position.
- A failed manual Trakt library refresh now shows an error and keeps cached items.
- Profile edits now distinguish between a failed save and a successful local save with a cloud sync error.
- Music keeps previously loaded library sections when a refresh fails. Check pause and resume while a song is buffering.
- Add the same song twice, shuffle, remove one copy and turn shuffle off. Check that the other copy stays in the queue. Closing Now Playing should also stop a pending album or artist page from opening.
- NuTube ignores late details from the previous video. If every download exceeds your saved quality limit, choose a size manually.
- In NuTube, use Retry if the next page fails to load. Check that the videos you already loaded stay in place.
- Check Library focus after sorting and filtering. In Discover, you can retry a failed page without starting over.
- Switch episodes while details are loading. The previous episode’s details should no longer appear.
- NuTube playback errors now include more technical details in the report without including video links.
- If copying settings fails, your choices stay on screen so you can retry.
- My Sports improves scrolling and channel matching. Try Plain Game Rows or Jump Between Cards in Sports settings. With Game Autoplay on, hold OK for live game details or to preview a matched channel before kickoff.
- Home and episode lists use the Calendar's air dates when it knows them. Please check that new episodes show on the right day.
- The Calendar asks again after a failed lookup instead of dropping the show.
- On Demand keeps your library and categories when an update fails, and shows episodes from providers that number seasons differently.
- NuTube and Shorts: OK after a playback error gets a fresh link.
- Music: a message shows when an artist or album page can't be opened, the queue is saved without slowing playback, and Google Drive uploads survive long uploads and a deleted folder.
- NuTube lists keep loading when Hide watched, Hide Shorts or hidden words leave nothing on a page.
