# Private test build notes

<!--
Private test notes: what's changed on dev since the last private test build (Build Private Test
App). Every change goes here with its "To test" steps, AND in TEST_NOTES.md without them. When the "What changed" box is
left empty, the private test build uses this list (headings with nothing under them are left out)
and then removes the lines it used, so the next one only shows what's new since. Typing in the box
uses the box instead and leaves this file alone.
-->

## Live TV
- Fixed: going Left from the guide to the groups right after leaving full screen could close the groups again and jump to the Guide button.
  - To test, best on the slower TV: play a channel in full screen, press Back to the guide, then Left until the groups open. They stay open with the highlight on your group, the first time too. Try it with Browse by channel name on and off, Left pressed twice quickly, a group far down the list, and a folded playlist. Right and OK still put the groups away and go back to the channels.

## Rewind Anytime

## Recordings

## Sports
- Team records also show on the big My Sports card. To test: highlight an upcoming NFL or NBA game in all four card styles.
- Team records (like 11-5) are back on game cards, in all four card designs: before the game, and in football during and after it too. Football records are hidden while Hide Scores is on.
  - To test: in Sports, look at NFL, NBA and NHL cards before the start, live and finished, in Split, Gradient, Stacked and Tiles. Records must not touch the score, the crest or the card's edge; try long ones (NHL 24-10-4) and a long team name in Stacked. Turn Hide Scores on: no football records. Try a larger Interface size.
- Games now have your Sports card design everywhere a poster shows, instead of your guide provider's picture: the guide, the play bar, the overlay, search, Recordings, the Calendar, and Home's channel rows and big picture. Recordings and replays never show the score.
  - To test, with a game on: 1) Guide: highlight the channel, both sizes of the info panel; another game later today; a game that is over (no score). 2) Play bar in full screen, channel up and down, and a game in catch-up (no score). 3) Overlay's details card. 4) Live TV search in all three views. 5) Home: a channel row with the channel in it, wide and tall cards, and the big picture on a Sports card and on that channel. 6) Calendar: Week, Month's small pictures and Agenda. 7) Record a game: its card shows in Recordings and Scheduled, still there a week later, never a score. 8) Change Match Card Design between all four, and the theme; turn Hide Scores on and off; turn Show Posters off (channel logo). A normal show and the show before a game keep their own poster.
- Point Spread, off by default: shows the favorite and the betting line on games, like KC -3.5, and whether the favorite is covering during and after the game. Turn it on in Settings › Live TV & extras › Sports › Watching.
  - To test: turn it on, then look at an NFL, NBA or NHL game before the start, live and finished: game cards, the big card, the game page, the info bar while watching, the info panel and the Game panel in the player. With Hide Scores on, only the line shows, never who is covering. Turn it off: it is gone everywhere. A league with no lines shows nothing extra. Another language.

## Movies, Shows and Home
- Add Tidy View rows to Home: Trending, Popular and Top Rated movies or series from your own playlists, a row of genre tiles, a row of director tiles, or one genre or director as its own row. In Reorder Home Catalogs, pick Add a row, then On Demand. They work with Tidy View on or off.
  - To test: 1) Settings, Layout, Reorder Home Catalogs, Add a row, On Demand: add Trending Movies, one genre (movies and series), Genres, one director, Directors. 2) Each shows on Home in Classic, Grid and Modern; move, rename, turn off and remove one. 3) OK on a genre tile opens its page with a Movies and a Series row; open a title, Back lands on the same card, Back again lands on the tile on Home. 4) See all on a one-genre row opens that genre. 5) Do it all with Tidy View turned off; it must still be off on the On Demand page afterwards. 6) Hide a genre in Tidy View: its tile and its row leave Home. 7) A locked or hidden group's titles and adult titles never show in any of them. 8) Pick one playlist at the top of On Demand: the rows on Home keep showing every playlist. 9) The phone page (manage from phone) offers the same choices.
- Tidy View opens faster after restarting the app, because the finished page is saved.
  - To test: open On Demand with Tidy View once, wait a few seconds, close the app fully and open it again: the rows, genres and directors are there right away. Then update a playlist: new titles show up without leaving the page. Switch profiles with different hidden groups: nothing hidden shows. Try the Fire TV too.

## Fixed
- TV Guide: the Search bar above the groups no longer touches the show's poster.
  - To test: open the groups in the guide with a poster showing: there is a small gap above Search, also when Search is highlighted. Try the smaller header, and Arabic or Hebrew with the preview on.
- Opening a movie's or show's details page no longer closes the app (a fault in 1.2.1-beta.11).
  - To test: hold OK on a movie and on a show and pick Go to details, from Home, Continue Watching, Search and On Demand. On the page check the cast, More Like This and its source, Trailer, Ratings and Collection tabs, a trailer, the season menu (hold OK on a season), Rate, and the background picture coming over from Home.
- TV Guide: Back from a later time lands on the current time again.
  - To test: in the guide, go Right 1 to 3 hours, 5 to 8 hours, and into tomorrow, pressing slowly and holding the button, then Back: the current half hour is at the left and the highlight is on what's on now, same channel. Then Up and Down stay at the current time. Try it with Browse by channel name on, and with a channel that has catch-up.
- TV Guide: the preview picture no longer covers the current time.
  - To test: in the guide, on a channel with catch-up go Left into a long show until the red clock sits under the picture: the whole clock shows. Try the smaller header and a larger Interface size.
- The settings button on the Sports and Downloads pages opens their own settings again, instead of sometimes ending up on Integrations. To test: press the gear on Sports and on Downloads several times, also right after opening the app; it opens that page with the highlight on it. Back goes to Live TV & extras. Then open Settings from the menu and move through the list as usual, in both settings styles.
- Torrents now stay inside the VPN when it's set to Full app: they wait until it's connected, and stop if it drops. They could start on your normal connection before. HTTP and HTTP + HTTPS don't cover torrents, and the VPN page now says so. To test, with the VPN on Full app: 1) Play a torrent: it plays, and the VPN page shows it connected. 2) Pick a profile that can't connect and play a torrent: it doesn't start and says why. 3) While a torrent plays, cut the VPN in Android's settings: it stops with a message. 4) VPN off: torrents play as before.
- The VPN page says clearly that what the VPN protects is blocked when it fails. To test: read the VPN page connected, connecting and with a server that doesn't answer.
- Buttons you changed under Remote buttons work in the TV guide again, and Find a button and Add a button hear your remote. To test: give Channel up another action for TV Guide, then press it in the guide; it must also work normally after resetting it. Open Find a button and press a few buttons.
- Downloads saved on a drive you no longer have, or that was formatted, can be removed from Downloads without plugging that drive in. If the file is still on the drive, it stays there.
  - To test: 1) Download a movie, an episode and a song to a USB drive, unplug it, then remove each one: the box says the drive isn't connected and Remove takes it off the list. 2) Do the same with Remove all on a show, and with an album. 3) With the drive plugged in, remove one: no extra text, and the file is gone from the drive. 4) Plug the first drive back in: the removed files are still on it and don't come back to the list. 5) Same with a network folder that's switched off (the text can take a few seconds to show).
- You can save a show that already aired from the guide again: hold OK on it and pick Save to Recordings, on channels with catch-up. It is in Program info too, and Record in Channel options now shows the name of the show it will record.
  - To test: 1) On a channel with catch-up, hold Left to a past show, hold OK, Save to Recordings: it shows up in Recordings as that show, not the one on now. 2) Hold OK on it again before it starts saving: Cancel recording. 3) Hold OK on a past show, Channel options, Program info: Save to Recordings is there and saves the same show. 4) Record in Channel options shows the name of the show on now. 5) A past show on a channel without catch-up, or older than its catch-up, has no Save to Recordings. 6) Shows on now and later still say Record.
- These choices now sync between your TV and phone: 24-hour clock, the Favorites, Recently Watched and All Channels groups, playlist headings in groups, episode numbers, and Live TV in search. The first time, the choice already saved in your account is used. To test, on the same account and profile, with this version on both, waiting about a minute after each change: 1) Before updating the phone, set the clock differently on phone and TV; after updating, the phone takes the TV's choice. 2) Change each of the seven on the TV and check the phone, then the other way round. 3) Restart both and check nothing went back. 4) Set one to only this profile and check the other device follows. 5) Change channel numbers, logos or posters on the phone: the TV must not change.
- Movies and shows on devices with less than 2 GB of memory: the buffer now shrinks when memory runs short and grows back when there is room, which may help with short hitches in very large files.
  - To test: on a small Fire Stick or box with standard buffer settings, play a very large movie (30 GB or more) for 15 minutes: watch for hitches about once a minute and for extra buffering. Seek a few times. The report has the line "Movie buffer follows free memory". On a box with 3 GB or more nothing changes and that line isn't there.
- With Score Delay on, opening the app shows the current score right away instead of an old one until the delay has passed. Changes after that are still delayed.
  - To test: Score Delay on 60 seconds, a live game on. Open Sports, close the app fully, wait for the score to change and open it again: the new score shows within a few seconds. The next goal still waits 60 seconds, and no old goal pops up as an alert.
- Turning Modern Sidebar on or off in Settings no longer jumps back to the top of Settings.
  - To test: Settings, Layout, scroll down to the sidebar options, turn Modern Sidebar on and off: the same page stays open and the highlight stays on the switch. Then Back, Left to the side menu, and open a few pages with each sidebar.
- On Demand movies and series your add-ons don't find, or are slow to answer for, now open on the normal details page with their description and cast, without using Fix match first.
  - To test: 1) Open an On Demand movie and a series that used to open on the plain provider page until you used Fix match: the full page opens, your playlist's copy plays, and Back lands on the same card. 2) Close the app fully and open the same title again. 3) A title already fixed with Fix match still opens as you picked it. 4) Open one from search and from a Home row. 5) A made-up or unknown title still opens the provider page, within about 4 seconds. 6) Adult titles still open the provider page.
- The guide's shows now run all the way to the edge of the screen, and their fades at the right and bottom are as small as the ones in Sports.
  - To test: open the guide and compare its right edge with a row in My Sports: the same narrow fade, right at the edge of the screen, with no empty strip after it. The half hours, channel names, info panel, preview and top buttons are the same size and in the same place as before. Guide rows on Auto: the cut-off row at the bottom runs to the edge of the screen and its title is readable. Guide rows on a number: the last row is whole, with no fade. Go right and left through shows, open the group list, switch to Channels and back, and try the largest and smallest Interface size.
- New titles from your playlists go in their Tidy View genres again, instead of staying in Other.
  - To test: update a playlist that has new movies, open Tidy View: they are in their genres (a few seconds later), not only in Other.
- Favorites, your own groups and hidden or locked groups you set to "This profile" or "All profiles" are combined between your devices, instead of one device's list replacing the other's.
  - To test, same account and profile on TV and phone: 1) On the phone, Profiles & Sync, Other settings, set Favorite channels to "This profile". Wait a minute, open Live TV on the TV: the favorites of both are there on both. 2) Add one on each device and remove one: both end up with the same list. 3) The same with a hidden group.
- How often playlists and guides update now syncs between your devices.
  - To test: change "Check Playlists for Updates Every" and the guide one on the TV, wait a minute and check the phone; then the other way round. The first time after updating, the choice already saved in your account is used.
- More of the features we've added are now translated in every language.
- Live games stay on Today in All Events after midnight until they end, instead of moving to Yesterday.
  - To test: All Events with a game on at midnight (or set the clock/time zone so one is): it stays under Today and leaves Yesterday; once finished it is under Yesterday. Also with a sport and a league picked, and UFC.
- Channel up and down, Last Channel and Back do what you expect after a backup channel or a jump to another group.
  - To test: type the number of a channel in another group, then Channel Up: the next channel in the lineup plays. Watch A, then a channel that switches to its backup: Last Channel goes back to A. Watch A, open the guide, hold OK on another station and choose one of its streams: Last Channel goes back to A. Open the channel list in full screen and hold Back: only the list closes.
- The remote's Play/Pause works while you're in Quick Channels, and picking a channel there no longer opens the bar again. A spot you marked on the seek line but didn't confirm is forgotten when the bar hides.
  - To test: pause, open Quick Channels, press Play/Pause. Pick a channel there: the full bar stays closed. In a recording, move the seek marker, wait for the bar to hide, then press Right once: it jumps from where you are.
- Pausing or recording some streams could fill the memory and close the app.
  - To test: pause, rewind and record a normal .m3u8 channel and a .ts channel: they work as before. If you have a channel whose link says .m3u8 but isn't one, pause it and leave it a few minutes: the app stays open.
- Rewind Anytime carries on from the right spot after a hiccup.
  - To test: a 10-minute buffer on an .m3u8 channel, watch 30 minutes, rewind a little, then turn the network off and on for a moment.
- Radio channels no longer restart when you go in and out of full screen.
  - To test: play a radio channel in the guide, go to full screen and back: the sound doesn't drop. Do the same with a normal TV channel.
- Multiview keeps playing when a playlist update only changes a channel's name, logo or number.
  - To test: four channels in Multiview while a playlist updates: no pane goes black.
- Guide search: Left from the results no longer gets stuck, and an empty search stays in the group you're in.
  - To test: in a group that isn't the default one, open Search and press OK with nothing typed: you stay in that group.
- Recordings: stopping a series puts the highlight back on the list, so a second OK can't stop another series.
  - To test: Recordings › Series with two or more series: stop one from its card and press OK again.
- Reminders that came due while the app was in the background no longer show up hours later.
  - To test: set a reminder on a game, leave the app before it's due and come back an hour later: no pop-up. With the app open it still shows.
- Sports: "Game page" opens the game page with Game Autoplay on too.
  - To test: Game Autoplay on, play a live game in the video window, then Game page.
- NuTube: likes, comments and channel details load again after they failed, and pressing Like twice counts once.
  - To test: open a video with the network off for a moment, close it and open it again: Like works. Press Like twice quickly: the count moves by one.
- Seekr works with Seek Thumbnails turned off.
  - To test: with a Seekr key saved, turn Seek Thumbnails off and seek in a movie: Seekr's pictures show. Turn Use Seekr off too: none show.
- Movies: less work in the background while a movie plays, which may help with short hitches on small devices.
  - To test: play a big movie for ten minutes on the Fire TV and watch for hitches about once a minute.
- Sports: score alerts are only for the teams you follow again. To also get them for every game in the leagues you follow, turn on "Alerts for Leagues I Follow" under Scoring Alerts in Settings › Live TV & extras › Sports. It's off by default.
  - To test: follow the Premier League and one of its teams, with Scoring Alerts on. New switch off: only that team's goals and final scores pop up, also during a movie. Switch on: every game does. Scoring Alerts off: the switch is greyed out. Change it and its "Applies to" choice, and check the phone follows after about a minute.
- On Demand: trailers show their video at the top again with Tidy View on, there's no more line beside them with it off, and Tidy View's rows stay still when you go left and right.
  - To test: Modern layout, trailers on in Settings › Layout. On Demand with Tidy View on: stay on a movie until its trailer starts: the video shows at the top right and its edges fade out softly. Tidy View off: the same, with no line down the screen. Try both with another background colour, with the full screen hero on, and with a title that only has an upright poster.
  - Tidy View on: go left and right along a movie row, Genres and Directors: the rows don't move up or down. Up and Down still bring each row to the same place under the hero, down to the last row and back.
- The fades at the edges of lists now match in the guide, Channels, Sports, the Calendar and On Demand. They're narrower, so they no longer cover the last shows on very big TVs or dim the channel you're on, and they stay the same size at every Interface size.
  - To test (#322): open the guide and look at the right edge: shows still fade out fully, in a strip less than half as wide as before, and their titles are readable. Scroll right a few times, then try the largest and smallest Interface size: the strip stays the same width. At the bottom, only the cut-off row fades, in a strip like the right one: move down to the last whole row and it stays fully bright, at each Interface size. Check the group list on the left the same way, and that the last channel in a group has no fade.
  - Channels tab: go to the last channel and the last group: the one you're on is fully bright. In the middle of a list, only the cut-off row at the bottom fades.
  - Sports (My Sports, All Events, a league), Calendar rows and On Demand with Tidy View on: cards fade in the same narrow strip at the edges, and scrolling stops where it did before. Try Sports with a tinted background too.
  - The sport icons and dates in Sports, the leagues in Follow, and the guide sources in Assign EPG have a thinner fade.
- Sports: opening the app no longer pops up "Final" and score alerts for games that ended while it was closed, and a league you turned off is also gone from Home.
  - To test: open the app the morning after a followed team played: no pop-up for that game; a goal while the app is open still pops up. Follow one team, turn its league off in Edit League List: its games are gone from a Sports row on Home too.
- Sports: games still on after midnight Eastern keep updating, and replays and your recording show up when a game ends while its page is open.
  - To test: follow a late West Coast game past midnight Eastern: the score keeps moving. Keep a game page open until the end: Full replay and Your recording appear.
- Sports: OK works on the "Record for" row, Up reaches the row of teams you follow after scrolling it, and Left and Right follow the tabs in Arabic and Hebrew.
  - To test: try each one; for the last, set the app to Arabic and open the Game panel while watching a game.
- Rewind Anytime no longer gives up when a USB drive is slow to wake up.
  - To test: with Rewind Anytime on and saving to a USB drive, change to several channels (.ts streams) and rewind each. Also on the Fire TV: no slowdown or crash when changing channels a lot.
- Recordings: a recording that can't start or is stopped at once cleans up after itself, a drive pulled out ends the recording in the list, "Tomorrow" is right across New Year, and the 24-hour clock is used everywhere.
  - To test: pull the USB drive out while recording: the recording ends in the list and the channel can be recorded again. On Dec 31, schedule something for Jan 1: it says Tomorrow. With the 24-hour clock on, check Recording now and episode rows. In Spanish, New Recording: OK on Start time, then Set.
- Multiview: more channels start on the first try.
  - To test: open .ts channels that answer with a playlist in Multiview.
- Channels from an add-on no longer disappear when the add-on is busy and answers with an empty list. A list that really is empty clears after about an hour.
  - To test: update an add-on list while the add-on is off or busy: the channels stay. A sports list with nothing on is empty after three updates spread over more than an hour.
- Assign EPG lists the channels of a guide that is still being loaded.
  - To test: add a guide and open Assign EPG while it loads.
- A card you remove from Home's Upcoming row stays removed.
  - To test: remove a Calendar card from Upcoming, open the Calendar, go back to Home.
- Reminders no longer play a channel from a playlist that's turned off for the profile in use, and the rows on your TV's home screen use the right profile's favorites.
  - To test: set a reminder, switch to a profile with that playlist off, press Watch when it comes up: nothing plays. On a second profile, close the app and check the launcher rows later.
- Pressing Update now or Sync now several times no longer starts the same update over and over.
  - To test: press Update now (all, and on one playlist) and Sync now several times quickly: it runs once.
- NuTube live streams: going back many times quickly no longer loads the rewind again for every press.
  - To test: in a live stream, press back many times quickly: it goes to the last spot you picked.
- Music: a like and a quick undo reach your account in the right order.
  - To test: like a song and undo it at once: the heart in YouTube Music is off.
- Music downloads: Right goes back into a list you had scrolled.
  - To test: scroll an album's songs, go Left to the albums, then Right.
- Large channel lists use less memory, and Home, the Calendar and Sports do less work in the background.
  - To test: use the app as usual with a large playlist; press Home during a live game and come back: scores catch up at once.
- Favorites, hidden channels and your own groups no longer disappear on every device when playlists are left out of sync but favorites are synced. Each device needs this update. To test: in Profiles, sync & backup turn Playlists and logins off and leave Favorites and groups on. Two devices, each with its own playlist added by hand, each with a few favorites. Close and reopen both apps and sync a few times: each keeps its own favorites. Delete a playlist on one: only its own favorites go, the other device keeps everything. Then with playlists synced: delete a playlist on one device and it goes on the other, along with its favorites and hidden groups.
- Setup pages you open on your phone (add-ons, debrid, Usenet, poster service and more) now show the right address when the TV is connected by cable and a VPN is on. They could show the VPN's address, which the phone couldn't open.
  - To test: connect the TV by cable with Wi-Fi off, turn the VPN on (Full app), open Manage add-ons from your phone and scan the code: the address is your home one (like 192.168.x.x) and the page opens. Try it with the VPN off and on Wi-Fi too.
- Backup servers for Xtream playlists now sync to your other devices, and are included in backup files. Each device needs this update. To test: 1) Two devices on the same account, both on this build. Add a backup server to an Xtream playlist on one, wait a minute, open Live TV on the other and edit the playlist: it's filled in. 2) Change it on the second device and check the first. 3) Clear it on one: it clears on the other and stays cleared. 4) A phone and a TV together. 5) With one device still on an older version, the updated ones keep their backup servers. 6) Save a backup file, delete the playlist, restore: the backup servers are back.
- Edit League List: every league can be turned on or off again. Leagues were stuck on "Following" when you only followed a team that plays there; now "Following" means you follow the whole league, and a league that is on because of a team says which team. Turning one off hides it from All Events; your teams' games stay in My Sports.
  - To test: follow one Serie A team and no league, then open Edit League List. Serie A, Coppa Italia, the Champions League and so on have a working switch, and those not normally shown in your region say "On because you follow" with the team. Turn the Champions League off: it is gone from All Events, the team's own Champions League games are still in My Sports, and it is still off after reopening the app. Unfollow the team: it stays off. Turn it on again. Follow a whole league: it says "Following"; turn it off, stop following it and follow it again: it is back on. Turn all off / Turn all on now cover followed leagues too. Check phone and TV agree after syncing.
- The guide stays on the current time when you open a group. It used to jump back up to two hours when the first channel was showing a long movie. **Back** also returns the guide to the current time now.
  - To test: open a group whose first channel is over an hour into a movie; the times should start at the current half hour. Press Right, then Left back onto the movie (the times go back to its start), then Back: the times return to now, and Back again opens the groups. Try it with Change channel from the names list on, and late in the evening.
- A playlist that's turned off for a profile is no longer used for that profile's backup channels, in the Backups list, when a channel won't play, or for series recordings. Hidden channels and groups still show up as backups.
  - To test (#317): with the same channel in two playlists, turn one playlist off for a profile. On that profile its copy is gone from Backups and from a series' Backup Channels, and a failing channel never switches to it. Another profile still has it. A hidden channel or group in a playlist that's on still shows in Backups.
- Groups locked with a PIN on your phone or another TV stay locked the first time two setups are combined, instead of only one side's locks being kept. To test: Lock a group on the phone and a different one on a TV that hasn't synced yet, then turn sync on: both stay locked and the PIN still works.
- When a series' episodes can't be loaded, On Demand says so and has a Retry button, instead of saying the provider has no episodes. To test: Turn the internet off, open a provider series that isn't on TMDB, then turn it back on and press Retry. The highlight should land on the first episode.
- Reminders for shows and games come up whichever profile is in use, not only the one that set them. To test: Set a show reminder and a game reminder on one profile, switch to another and wait. Each pops up once, and is gone from the first profile after. Another profile's game never switches the channel by itself.
- The settings for recognizing openings by their sound are now in every language. To test: Switch the app to another language and open Playback, Skip Segments.
- Trakt: signing in uses Trakt's new address, which it requires from February 1, and you're no longer signed out of Trakt when it only has a passing problem.
  - To test: disconnect Trakt and connect it again; the address shown is auth.trakt.tv/activate. Watch something and check it shows up on Trakt. A sign-in from before the update should just keep working.
- When a movie or episode's link has expired, only the same file is opened again, never a different one from the same add-on.
  - To test: open something you started a day or more ago with Reuse last link on, from a debrid add-on: it should carry on with the same file at the same spot. If that file is gone, you get the error or the next source, like with any dead link.
- A new TV no longer replaces your account's add-on list when you add an add-on right after signing in; it's added to the list.
  - To test: on a TV with the app's data cleared, sign in and add an add-on right away, before your own add-ons show up. After a minute your other devices should still have all their add-ons, plus the new one. Then remove one on the TV and check it goes on the others too.
- The setup pages you open on your phone (add-ons, plugins, debrid text, badges, posters and subtitle fonts) now need the code in the address on the TV, so nobody else on your Wi-Fi can open them.
  - To test: open each page by scanning the QR code, change something and check the TV gets it; do one by typing the address by hand. The same address without its last part should say the link is no longer valid.
- More Stalker portals play: some write their links in a way that wasn't understood.
  - To test: play a few channels and a movie from a Stalker portal, best one that said a channel's link was unavailable before.
- onn 4K Pro: DTS sound no longer makes the picture stall.
  - To test: only on an onn 4K Pro: play a movie with DTS sound through a receiver or soundbar for a while, skip and pause. On other TVs nothing changes.
- NuTube: the message shown when a video stops is now in your language.
  - To test: set the app to another language, play a NuTube video and unplug the network until it stops: the message is in that language, and OK tries again.

## NuTube and Music
- NuTube videos can play at 2.5× and 3×.
  - To test: pick 3× on a NuTube video (gear, Playback speed), then open another video: it starts at 3× too. Set it back to normal.
- New NuTube play bar, laid out like YouTube's: like, dislike, subscribe, comments and save to playlist are now buttons on the bar, and quality, speed, audio and loop moved into its gear. The tops of the next videos peek out under the bar. It follows your Nuvio theme.
- In NuTube videos, Down now brings up the play bar (it used to open the side panel). Press Down again for the next videos.
  - To test: Down, Down, Up and Back on the bar; every button and every line in the gear; Description, Comments and Save to playlist close with one Back; like while signed out says to sign in; a live stream (Go live, Live chat); a theme other than White; a large Interface size.

## Settings
- The VPN page shows your VPN's address first, and OK on it opens the full connection details. To test: press OK on the connection card, then Back: the highlight returns to it.
- The Usenet page and its first-time notice now say that logins sync, encrypted, with your playlists. To test: open Settings › Usenet and read the text under Search built-in indexers.
- Backup channel order (grouping, playlist, quality and heading order) now syncs under Behavior and options instead of Look and layout, like on the phone. To test: turn Look and layout off, change the backup order on one TV and check the other gets it.

## Other
- Now built on Nuvio 1.2.0 (Stable), which only changes the version number from beta.11.
  - To test: Settings › About shows the right version, the private test app still offers its next update, and add-ons load.
- Newest Nuvio (1.2.0-beta.11) is in: Background Mode for Home and title pages, light or dark glass for the side menu, trailers that carry on into the title's page, and Nuvio's own fixes.
  - To test: Settings › Layout, Background Mode on Cinematic and on Dominant Color: Modern Home, a Live TV row, a channel playing on Home, then On Demand (it keeps the theme's background). Side menu on Light glass, with all our pages in it. Classic and Grid Home. A trailer on Home, then OK. Text sizes everywhere at 1080p and 4K.
- Sports: games with the USA or Czechia now find their streams in your add-ons.
  - To test: a USA game at the World Juniors with a sports add-on (HighFly and the like) on: its page lists the add-on's streams, and never another game's.
- Sports: winter sports are here: biathlon, alpine and cross-country skiing, ski jumping and more. Follow them in Pick Your Teams, under More Sports.
  - To test: after the daily data update (about 4:15 AM Eastern), Sports › Pick Your Teams › More Sports lists them. Follow Alpine Skiing: races show their place, two downhills in a row both show, and a race with no time yet says "Time to be confirmed".

## Thanks
- CoreyHayward, for the VPN connection details.
- CoreyHayward, for showing the current score right away with Score Delay on.
- deirdeezy, who found why USA games missed their add-on streams and sent a fix.
- dwk001, for Point Spread in Sports.
