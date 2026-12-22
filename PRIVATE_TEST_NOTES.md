# Private test build notes

<!--
Private test notes: what's changed on dev since the last private test build (Build Private Test
App). Every change gets the same line here AND in TEST_NOTES.md. When the "What changed" box is
left empty, the private test build uses this list (headings with nothing under them are left out)
and then removes the lines it used, so the next one only shows what's new since. Typing in the box
uses the box instead and leaves this file alone.
-->

## Live TV
- In Modern Guide layout, try 3 to 6 half-hour slots or keep Auto. Hide programme times in the grid to try two-line titles. Check the timeline after changing slots with channel badges off.
- In the Modern Guide, hide the favorite star and catch-up icon separately under Live TV display → Groups & channels → Channel rows. Check that long names gain space and that turning badges off in logo-only mode widens the programme grid without enlarging logos.
- The Modern Guide keeps ongoing programme titles visible as you scroll and leaves more room for channel names.
- When changing channel order, the remote skips unavailable arrows and keeps the highlight on the moved row.
- Multiview checks streams once when you return. The remote skips unavailable buttons. Open Layout from the top bar and press Back to return to that button.


## Rewind Anytime

## Recordings
- New recording schedules are saved before they are activated. Check that a scheduled recording survives an app restart and that a failed save shows a warning.

## Sports
- In Modern All Events, press Down from Today to reach the games and Back from a game row to open the side menu.
- A manual channel search takes priority over an automatic scan for the same game.
- Open team selection or rearrange sports from Settings. Press Back and check that the highlight returns to the setting you opened.
- Sports skips add-on notices that say no streams are available and keeps looking for playable feeds.
- On a Modern game page, both scores fit beside the preview. Try a channel near the bottom of the list. The highlight should stay there while it plays.
- After unfollowing a team, check that you can keep moving through the list.
- My Sports: "Live and today" now shows only games that are live or start today, and is hidden when there are none. The row under it is now "Upcoming" and starts with the next days, so a game no longer shows in both rows. Please check both rows on a day with games and on a day without.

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
- Updated to Nuvio 1.2.0-beta.9: smoother movie and show pages, opening straight on the right episode from the Calendar and after the player, better automatic subtitle sync, right-to-left fixes, and MDBList and Home fixes. Please check Home, movie and show pages, the side menu, subtitles and Continue Watching.
- Updates: everyone now starts on Stable. Frequent test builds are only for people who pick Beta in Settings › About › Update channel and confirm the warning, and switching back offers the last Stable version when it fits.
- My Sports improves scrolling and channel matching. Try Plain Game Rows or Jump Between Cards in Sports settings. With Game Autoplay on, hold OK for live game details or to preview a matched channel before kickoff.
