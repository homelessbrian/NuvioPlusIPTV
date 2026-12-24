# Private test build notes

<!--
Private test notes: what's changed on dev since the last private test build (Build Private Test
App). Every change gets the same line here AND in TEST_NOTES.md. When the "What changed" box is
left empty, the private test build uses this list (headings with nothing under them are left out)
and then removes the lines it used, so the next one only shows what's new since. Typing in the box
uses the box instead and leaves this file alone.
-->

## Live TV
- Seek thumbnails: the preview card now shows on the first ◀ / ▶ press too, even when that press is what brings the bar up. To test: let the bar hide in catch-up, a recording and rewind, press ◀ once, and check the card appears with the picture or "Making thumbnails…".
- Move several channels or groups at once (Discord #233): hold OK on a channel in Favorites, one of your own groups or a playlist group and choose Reorder channels…, or hold OK on a group and choose Reorder groups…. Hold OK ticks more than one, OK picks them up, Up / Down moves them together, Left / Right sends them to the top or bottom, OK puts them down and Back saves. To test: move a few favorites that aren't next to each other, a long list, groups with playlist headings on, and Group duplicate channels on.
- Assign EPG shows its buttons and guide tabs again (Discord #280): Search, Unassigned, Full scan, Unassign, Next and Previous channel, and a tab for each guide now stay above the list instead of being scrolled out of sight. Right in the list jumps to Search, and Search starts with the channel's name. To test: open it on a channel far down a big guide, switch guide tabs, search, and assign a few channels in a row with Next channel.
- The guide looks after its listings better (bArKEr): a guide that comes in nearly empty no longer replaces a good one (it's used after three downloads in a row), time shifts no longer cut off shows at the ends, playlists sharing one built-in guide each keep their own time shift, guides left out on low-memory TVs are tried again after a restart, later days are read in on time, and more kinds of guide files work. To test: a playlist with a time shift, Update now, then a restart.
- Assign EPG (bArKEr): picks are applied right away, even while something is playing or when you leave Live TV quickly, a channel whose picked guide was deleted goes back to its automatic match, and Automatic no longer picks another country's channel. To test: assign, change and undo a guide while a channel plays.
- Moving around the guide (bArKEr): Up and Down keep working after a lot of scrolling, holding Left or Up works on remotes that send no repeats, and the highlight comes back after hiding a group, searching or closing the PIN box. To test: hold Left on a catch-up channel, Up and Down at both ends of the list, and a search opened from the group list.
- Record in Program info records the show you're looking at, not what's on now (bArKEr). To test: Program info on a later show, Record, then check Recordings.
- Small fixes in Live TV menus (bArKEr): Manage visibility for groups always saves, Copy several can go into a new group, long pop-ups scroll at bigger interface sizes, and search ignores capitals in accented letters. To test: each of these once, with Interface size on its biggest setting.
- Stalker portals: one bad channel in the list no longer stops the whole update (bArKEr).
- Live TV shows your Favorites (or the group it opens on) right away more often, while the full channel list loads behind it: also when favorites come from hidden groups, after a playlist update, and when the app was still running in the background (Discord #286). To test with a big playlist: open Live TV on Favorites after a full restart, after Update now followed by a restart, and after leaving and reopening the app; hidden channels must stay hidden, and the highlight must stay on the same channel when the full list arrives. The report has a new "Live TV opened" line near the top with the timing.
- 24/7 channels whose guide only lists episode names ("S4.E26 · The Maid" on "24/7: My Wife and Kids") now show the show's poster instead of another title with the episode's name, and Find & Stream opens the show (Discord #281). On other channels, a title that starts with an episode number uses the guide's own picture. To test: a 24/7 show channel, a 24/7 actor or movie channel (each film keeps its own poster), and the play bar, guide, overlay and search.
- MPEG-2 channels (HDHomeRun and other antenna tuners) on Amlogic boxes: the app no longer copies the screen to check for a frozen picture, a possible cause of the green/pink picture and box restart (Discord #226). To test on an Onn 4K Pro or Fire TV Cube 3: a 1080i and a 480i channel, in the preview and in full screen, for a few minutes each.
- "Open Live TV On" works again: with Favorites or Default group picked, Live TV opens there every time, not on the last group (Discord #255). To test: each choice on the Guide and Channels tabs, with and without a channel playing, right after the app starts, and Back from full screen (stays on the channel you watched).
- Guide updates with several guides are faster on TVs with memory to spare (bArKEr): two guides download at once and the next is read ahead. Please update your guides, also while a channel plays, and check that the listings are complete.
- Guide (bArKEr): OK on the live show goes to live after watching a past show, typing the number of a grouped duplicate finds it, the guide stays put at midnight, and Arabic and Hebrew line up with the times.
- Fix match no longer says "No results" when it found some, and Automatic works on copied channels (bArKEr).
- Parental controls (bArKEr): locked groups now stay locked in Recordings, the Calendar, reminders, the last-channel button and the TV's home screen rows, and lock again when you switch profile, change the PIN or reopen the app. Restoring a backup asks for the PIN. To test: enter the PIN on Recordings, switch profile, and check that locked recordings are hidden again.
- Signing out keeps your Live TV setup (bArKEr). If a different account signs in afterwards, the app asks before syncing instead of mixing the two setups. Please try it if two people share a TV.
- Automatic backups are now kept inside the app instead of in Downloads, so uninstalling the app removes them (bArKEr).
- The sleep timer keeps a channel stopped when you come back to the app, and add-on channels get a fresh link after a break (bArKEr).
- The player's Recent and Favorites lists leave out hidden channels, and a playlist or guide form saved without an address says so (bArKEr).
- Translated settings no longer show extra quotation marks, and long names in Live TV menus get a second line (bArKEr).

## Rewind Anytime

## Recordings
- Removing or changing the network folder no longer freezes the app when the computer or drive isn't answering. To test: turn the drive off while a recording is waiting to copy, then press Remove.
- A recording cut off by a restart or power cut carries on as a second part, and a cut-off catch-up save downloads again (bArKEr). To test: restart the TV during a recording.
- Recording a show while the one before it is still in its extra time now works, deleted recordings stay deleted, and episodes the guide moves are recorded at the new time (bArKEr).

## Sports
- Saved games stay when part of a week or season can't be read (bArKEr).
- Pick Your Teams lists every league again, including the ones without teams: Boxing, MotoGP, Darts, Snooker, WWE, AEW, Cricket, Formula E and more (Discord #254, #256). Leagues you already follow show up by themselves. Holding OK on a league in Edit League List can now follow it, and Follow a name, Exclude titles and the choice between scheduled events and TV guide listings are back. To test: Racing, Fighting, Darts and Snooker in Pick Your Teams, follow and unfollow Boxing from both pages, add and remove a name and an excluded title, and check that the highlight comes back after each pop-up.
- New: All / IPTV / Add-ons buttons on a game's channel list, when the game has both kinds (bArKEr).
- Hide Scores also hides results in cricket, match endings, and highlight titles and pictures (bArKEr).
- Sports keeps the highlight when a row or button goes away, Table opens the right league, Back stops Game Autoplay while it looks for a channel, and From the start no longer plays the live channel first (bArKEr).
- More Sports labels are translated into every language.

## Other
- Up and Down no longer jump over buttons at the edge of the screen. Fixed in: Pick Your Teams (Follow every game, the league row, short rows of teams), Edit League List, the All leagues list, a game page's Line-ups and Full table buttons, Calendar's Month view (the ‹ › buttons), Recordings and Downloads (Watch / Stop / Cancel at the top while something records or downloads), Live TV results in Search, Music (Show all in Search, short rows in Explore, Navidrome and WebDAV pages) and a NuTube channel's Subscribe button. To test: in Pick Your Teams go down and up one press at a time on Tennis, Wrestling and NFL, and on the other pages check that every button can be reached with Up and Down.
- One press of OK pauses or resumes a movie or show again. When the player's buttons were hidden, the same press also clicked Play, so it took two. To test: let the buttons hide and press OK once to pause; press OK again to play; wait for the pause screen and press OK once to play; hold OK for a second; then move to other player buttons and press them.
- Sync no longer undoes changes made on this TV while a sync is running, and guides picked in Assign EPG are combined channel by channel between TVs (bArKEr). To test: change favorites on one TV and assign a guide on the other, then let both sync.
- NuTube and Music: a fix for playback stopping after about a minute, and a try with another YouTube connection when one is refused (bArKEr). To test: play several videos and songs well past one minute, signed in and signed out, and skip around in them.
- Music (bArKEr): lyrics show sooner, mixes stay when there's no internet, more search results load after a new search, Last.fm plays that couldn't be sent go out later, and new artists count in a full history. To test: lyrics, a second search scrolled to the end, and a Last.fm play with the internet off.
- On Demand series ask for new episodes once a day instead of only after a restart (bArKEr).
- Removing a new-episode card on Home only removes it for the profile you're on (bArKEr).
- Seek thumbnails that couldn't be made while playing are tried again when you pause, and 24/7 posters are no longer remembered wrong after a failed lookup (bArKEr).
- On Demand (bArKEr): Continue Watching opens titles watched from your provider, an update that stops part-way keeps your titles, and two crashes on title pages are fixed.
- Home shows Continue Watching without any add-ons installed (bArKEr).
- NuTube (bArKEr): Back, Try again, Previous and Next work properly, louder volume choices are really louder, and a refused video waits longer for a working link. Automatic subtitles now start switched off, and only the newest 500 videos keep their place.
- Music (bArKEr): fixes for a crash, wrong songs, playlists over 100 songs, autoplay and Radio, and all Now playing buttons fit at big sizes. NuTube and Music settings are translated.
- Signing out keeps your Downloads list (bArKEr).
- Live TV's ⚙ menu has Manage groups and Manage channels, for hiding or showing many at once, and every line now has an icon.
- Live TV's channel and group menus are now translated into every language.
- On Demand's Tidy View posters now follow Home's card size, corners and landscape posters, not the guide's Interface size.
- The background that goes with your theme now also shows on On Demand (Tidy View on or off, folders and See all), Downloads, Multiview, NuTube, Music, a recorded show's page, and Search opened from the guide or On Demand.
- Hold OK on a source of a movie or episode to choose Internal or External player just for that one, without changing your player setting.
- The show's title on the Live TV play bar is bigger and stands out from its times.
- Home's Live TV rows have a switch to hide channel numbers (the row's own options).
- The Live TV play bar's Pause button can be switched off (More › Play bar layout › Play or pause). It still shows when the channel is paused or behind live.
- Settings › Downloads has a switch to hide the Download button on movie pages.
- Changing Live TV channels now goes to black until the new channel starts, instead of holding the old channel's picture. A channel that reconnects still holds its picture.
- Sharing, webhooks, Home live preview and the newest Live TV settings are now translated into every language.
- Music is now translated into every language.
- NuTube is now translated into every language.
- The built-in VPN screens are now translated into every language.
- Ukrainian: fixed words with an apostrophe, which stopped the last test build and could show a stray backslash.
- Search: fixed a mistake in the Search page's code that stopped the last test build.
- Playback › Up Next: "Are You Still Watching?" now always shows. It is greyed out, with a note, while Auto-play Next Episode is off.
