# Private test build notes

<!--
Private test notes: what's changed on dev since the last private test build (Build Private Test
App). Every change goes here with its "To test" steps, AND in TEST_NOTES.md without them. When the "What changed" box is
left empty, the private test build uses this list (headings with nothing under them are left out)
and then removes the lines it used, so the next one only shows what's new since. Typing in the box
uses the box instead and leaves this file alone.
-->

## Live TV
- Paused TV: changing channel while live TV is paused or behind live now asks first, so you don't lose your place by accident. To test: pause a channel for a minute, then change channel with Up/Down, CH+/CH-, a number, the last channel button, Quick Channels, Backups, overlay mode and from the guide. Each should ask with Keep watching highlighted; Keep watching (or Back) stays where you were and the remote still works, Change channel switches. Hold Down and check it doesn't answer by itself. Rewind a minute with Rewind Anytime on and check it asks; go live and check it doesn't. An automatic switch to a backup never asks.
- Shows side by side in the guide are as close together as the rows (#728). To test: move around the guide and check the highlight's outline is whole, the progress line stops at the red now line, and short shows can still be read.
- The TV guide has a smaller gap between channels, and tiles in the guide and the Channels tab have slightly smaller rounded corners (bArKEr's #715, with the corners kept rounded). To test: move around the guide and check the highlight's outline is whole on every side, also on the first and last row; open the group list and check its tiles line up with the channels; turn on Mark the playing channel and check its outline is rounded; then look at the Channels tab.
- Posters in the guide, play bar, overlay and Recordings now come from your custom poster source like the rest of the app, also for titles your add-ons don't have, titles picked with Fix match, and 24/7 channels that play one show or film. Changing the source changes them without clearing posters, and a title the source has no picture for keeps its normal poster. To test: Matilda in the guide, a title with Fix match, a 24/7 channel, then change or remove the poster source and open the guide again.
- Guide updates are faster, use less storage and carry on in the background. To test: update with several guides, also while a channel plays and after pressing Home; check that rows don't show doubled shows.
- Big add-on playlists are added much faster. To test: add or refresh a PenguPlay and an AIOStreams list, and open channels from it while it is still loading.
- Backup channels follow one shared rule everywhere (country, language, East/West). To test: open Backups on channels you know have copies and check that none are missing or wrong.
- Channel names use the whole row in the list over the video. Renaming a locked group keeps it locked. Google Drive restore saves a backup of this TV first.
- Long channel names keep their endings (#712). To test: look at channels with long, similar names in the guide, the Channels tab and Backups.
- Channels whose .ts link is really HLS start faster (#719). To test: open one, leave, open it again; also open normal channels and check they start as before.

## Rewind Anytime
- Works on channels whose .ts link is really HLS (#720). To test: with Rewind Anytime on, open one full screen, skip back, go live, change channel and come back; do the same on a normal channel.

## Recordings
- The app no longer closes when reopened during a recording, and back-to-back recordings on one channel start on time. To test: record two shows in a row, and leave and reopen the app while recording.
- Channels whose .ts link is really HLS record properly (#720). To test: record one for two minutes and play it, then do the same on a normal channel.

## Sports
- Leagues you follow now send scoring alerts too, not just teams. Basketball, handball, netball and Aussie rules leagues only send the final score; a team you follow still sends every score. Scoring Alerts are off unless you turn them on. (#726, #727). To test: turn on Scoring Alerts, follow a whole hockey or football league and wait for a score; follow the NBA whole and check that only finals show up; then follow one NBA team and check its scores show. A game in an NBA followed whole should still have its Score alerts button.
- With Keep Live TV playing on Home on, a channel in the Sports video window keeps playing on Home (#725). To test: play a channel in the window, go to Home; do the same from a game page and after full screen and Back; check nothing carries over after Stop, from a replay, or with the setting off.
- New game card styles: Split (default), Gradient, Stacked and Tiles, with scores on the cards, matching My Sports banner, side panel, game page header and Now Playing, and a pop-up that asks once per profile. To test: open Sports on a profile that has used it before and check the pop-up opens on Split, that moving over the styles changes the banner under them, that Show Scores switches the numbers in the pictures, and that OK picks one and Back keeps Split; leave and open Sports again and check it doesn't ask twice; on a new profile check it comes after Pick Your Teams. Then for each style look at My Sports, All Events, a league page, the side panel, a game page and Now Playing, with a live game, an upcoming one, a finished one, a race or golf tournament, a fight card and tennis. Turn Hide Scores on and check no score shows and no team is faded. Check a cricket score fits, that UFC events with a poster still show it, that colors follow a different theme, and that moving along a row is as smooth as before.
- Home's Sports rows and the launcher's sports cards use the chosen style too, wide and tall (and square on the launcher), and every card takes a team's color by one rule: Sports pages, Home, launcher, Calendar, Multiview's games, pinned scores and tables. To test: for each style look at a Sports row on Home with landscape posters on and off, with a live, an upcoming and a finished game, a race or golf tournament and a fight card; check scores change by themselves and that Hide Scores takes them off. Then press Home and look at the launcher's rows in each card shape (Settings, Live TV, Home rows): no score, nothing cut off at the edges, and after picking another style they change once you leave the app. Compare one team's color on Sports, Home, the launcher and in Multiview's Sports list: it should be the same everywhere.
- Channel labels like UK, 8K or NM on a game's channel list no longer get cut off by long titles. To test: open a live game with a long title and check the label shows before the title on every row, also on the one that says PLAYING.
- World Juniors: teams show their hockey crests, and games are also found in guides that say "United States" or "Czech Republic". To test: open the World Juniors under Hockey, check the crests, and check that a USA game and a Czechia game find their channels.
- Games are found in guides in other alphabets. To test: check that your normal English games still find the same channels.
- Game pages keep asking add-ons until 30 minutes after the start, the side panel says what each channel shows during a game, and Back from full screen returns to the game.
- A failed channel's backup shows the game you picked (#711). To test: open a game on a channel that carries more than one game and doesn't play.
- With Video Window in Sports off, the hints say Hold OK goes full screen (#723). To test: turn it off and read the hint line on All Events.
- Opening a game again shows its add-on streams right away. Each add-on's streams stay until that add-on has answered, so a slow one no longer makes working links disappear. A search that's under way also finishes after you leave the game's page. To test: open a live game that has add-on streams, go back, open it again and check they are all there at once and stay while it looks again; open a game, start a channel full screen before the slow add-ons answer, then look in Backups; switch off an add-on and open the game again (its streams should be gone); switch profile and check the other profile's streams don't show.
- When an add-on stream of a game stops working, the app asks that add-on for a new link before it switches to another channel. To test: watch a game on an add-on stream for a long time, or open one whose links are old, and check it comes back on the same stream; with a stream that's really dead, check it still moves to another channel within a few seconds. A report has the line "trying a new link from its add-on" when it happened.

## Fixed
- Music videos: fixed the line that stopped the last Beta from building. To test: play a music video for more than a minute.
- NuTube and Music no longer stop after 30 to 60 seconds because YouTube refuses the video or song. If YouTube still refuses one, it's fetched another way and plays on, up to three times. To test: play several videos and songs for at least 3 minutes each, signed in and signed out, also a long video, a Short and a music video, and skip ahead a few times. Nothing should stop or pause for long. If one does stop, send a report right after: it has lines like "NuTube: HTTP 403 at 45000ms" and "NuTube: switched client from … to …".

## Settings
- Stalker portals: new **Box type** (MAG200 to MAG524) for providers that only accept one model, also on the add-from-phone page. To test: a portal that works now keeps working without changing anything. Pick another model, save, open the portal's settings again and check it stayed, also after a backup and restore and on a second device.
- Everything this app adds is under Settings › Live TV & extras, with "Applies to" on each setting (bArKEr's #704). To test: open each of the 11 categories with the remote and go Back out; search for a few settings by name.
- Backups say how it went again (saved, restored, failed). To test: Live TV & extras › Profiles, sync & backup › Backups, save one and restore it.
- Sharing a setting always uses the value of the TV you shared it from. To test on two TVs with the same account: set Card depth differently on each, pick All devices on TV A, wait a minute, open TV B and check it took A's; then change it on B and check A follows.
- Changing a shared setting from All profiles to only one profile (or back) follows on your other TVs. To test: with Card depth on All profiles and All devices, switch it to only your profile on TV A, wait a minute, and check TV B shows the same.
- A setting no longer goes back to an old value after switching Applies to back and forth. To test: change Sort sources, switch it to Only this TV and back to All devices, restart the app and check it stayed.
- Choices made in the old "Choices for each setting" list can be seen and changed back in Profiles, sync & backup › Sync › Other settings.
- Sync & backups is back in the settings opened by holding OK in the guide.
- New in TV guide › Guide Layout: favorite star, catch-up icon, guide rows, visible time slots, two-line titles, info panel artwork. To test: change a few in the guide's Display panel and check Settings shows the same, and the other way around.
- Long descriptions show two lines and open up on the highlighted row. New names: Starting group, Starting page, Backup order. To test: check that moving down a long page still feels smooth.
- New VPN choice, **App information around the VPN**: when scores, artwork, ratings or trailers don't load through a Full app VPN, they can load over your normal connection. Those sites then see your home address. It's off unless you turn it on, and channels, playlists and add-ons always stay in the VPN. (#718). To test, setting off: trailers, posters and channel logos load normally, with and without the VPN. Setting on, with a VPN server that doesn't work: scores, artwork and a trailer load, while channels and add-ons stay blocked. Must pass before a Stable release.

## Other
- Fixed: the app could close while moving quickly through Home, when the highlight landed on a row that had just been removed. The same protection was added to episode, comment and folder pages. To test: hold Up and Down on Home, also while rows are still loading, and check that coming back to a row still lands on the card you were on.
- Fixed: closing a movie or episode could leave some of its download memory in use. To test: with parallel connections on, open and close several big movies quickly, then play one and seek around.
- Home rows are put together away from the part of the app that draws the screen. To test: open the app and scroll Home right away, and use See all and folders.
- NuTube and Music are prepared when the app is installed or updated. To test: open both right after updating.
- Updated to Nuvio 1.2.0-beta.10. To test: a movie with subtitles, seeking in a Dolby Vision MKV, Match Frame Rate on, the Trakt library and its refresh button, Continue Watching with an upcoming episode, and opening and leaving a title and a folder.
- Episodes with "Embedded Streams" now also search your add-ons. Playable embedded links are listed first, trailers last, and a trailer never plays by itself. To test: with a metadata add-on that shows Embedded Streams, open episode 1 of a season with auto-play off and on; also open a title that only has embedded streams.
- Up and Down no longer jump over buttons at the edge of the screen. Fixed in: Pick Your Teams (Follow every game, the league row, short rows of teams), Edit League List, the All leagues list, a game page's Line-ups and Full table buttons, Calendar's Month view (the ‹ › buttons), Recordings and Downloads (Watch / Stop / Cancel at the top while something records or downloads), Live TV results in Search, Music (Show all in Search, short rows in Explore, Navidrome and WebDAV pages) and a NuTube channel's Subscribe button. To test: in Pick Your Teams go down and up one press at a time on Tennis, Wrestling and NFL, and on the other pages check that every button can be reached with Up and Down.
- Playback › Up Next: "Are You Still Watching?" now always shows. It is greyed out, with a note, while Auto-play Next Episode is off.
- Building the app gets more memory, because the last test build took twice as long as usual. Nothing changes in the app.
- Sports › All leagues: leagues like FIBA, EuroLeague, EuroCup, Liga ACB and non-league football are now listed, so you can hold OK to pin them. NBL (Australia) has its flag.
- My Sports: leagues you follow no longer go missing from the row at the bottom when the page opens quickly.
- Guide: "Program info" and "Fix match" now have icons in the menu you get when you hold OK on a show.
- Building the app uses its memory differently, after a build ran out of it. Nothing changes in the app.
- Seek thumbnails try a second way when the pictures come out black. To test: a movie that showed no thumbnails before.
- Crash reports include the app's memory during movies and episodes. To test: on the Fire Stick, send the crash report if a movie closes by itself.
- Boxes with 3 GB of memory or more load pictures, scores and streams faster.
- Arabic and Hebrew layout fixes, and many translation fixes in all languages.
- Trailers that YouTube sends as a stream play again (#717). To test: play trailers of several movies.
- Seek thumbnails work on https links with the fast reader (#722) and say when they are slow (#721). To test: seek in a few movies from different sources, also with the VPN on.
- The app no longer waits for an attached hard drive to spin up before it opens. To test: let the drive go to sleep, close the app fully and open it. Home should show right away and recordings on the drive should appear once it is awake. Also start a channel right away and pause it, open Recordings right away, and let a scheduled recording start on a sleeping drive.
