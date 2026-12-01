# Nuvio + IPTV 1.2.0-beta.4.3

## Highlights
- **Skip commercials in recordings (BETA):** the TV can find the ad breaks in your finished recordings and skip them for you. During a break a "Skip ad" pop-up appears already highlighted, so just press OK. Breaks are marked on the seek bar, and each recording shows how its check is going
- **On Demand Tidy View:** one switch in On Demand's top bar turns your movies and series into a Nuvio-style page: Trending, Popular and Top Rated rows, every title sorted into Genres, and a Directors collection with photos and bios. A movie that's in several playlists shows once, and you pick the copy when you press Play. Hold OK on a genre or director to hide it
- **Downloads:** save movies and episodes to the TV, an SD card or a USB drive and watch them offline. Download from On Demand, or from Home and a title's page (cached debrid torrents included). You see the file size first, and your place is saved in Continue Watching. Downloads has its own spot in the side menu, laid out like Recordings, and you can add a **Downloaded** row to Home
- **Live game panel:** while watching a live game, press the play bar's **Game** button for the live table, events, stats, line-ups and top players, in every sport. You can also turn on a goal pop-up
- **Channels from add-ons:** add an add-on's channel list (like Pengu Play or CNCVerse Bridge) as a Live TV playlist. Add-ons that have their own guide bring it with them
- **Remote buttons:** a new Settings section where you choose what each button does, for a press or a hold, on every screen. Changes can be undone, and app buttons like Netflix or YouTube can be used inside Nuvio
- **Group duplicate channels:** the same channel from several playlists shows as one row in the guide, and the other copies become its backups

## Live TV
- **Faster Rewind Anytime start:** channels show their picture right away while the rewind history saves in the background, instead of waiting a few seconds first
- **Channel filters** in the guide's ⚙ menu: filter by language or hide channels with no listings. A small tag shows while a filter is on, and your choice is kept and synced
- **Simple Live TV** (Settings › Live TV › Playback): OK in full screen opens big Recent Channels rows and an easy-to-read guide
- **Audio sync per channel** from the play bar's Audio page, remembered for each channel
- **Subtitle size and position** for Live TV, from the play bar's ⚙ › Subtitles or Picture & Sound
- **Rename a playlist** by holding OK on its heading in the guide. Renaming a playlist no longer downloads it all again
- A channel that keeps freezing reloads once, then switches to a backup copy of the same channel (needs Switch to a Backup Channel and automatic reconnect turned on)
- The Adaptive Live TV Buffer now eases off more gently when the buffer runs low, and builds back up sooner
- The playing channel shows up in Android's media controls and Google Home
- Send a guide file (.xml or .xml.gz) to the TV from the phone page
- Backups & Game Channels is now **Channel Order**, with preferred groups added. Sports uses the same order
- Keep List Open now also covers the Backups lists and the Multiview picker
- VPN: a new **Allow LAN access** switch for local add-ons and devices, and playlist and guide updates now go through the VPN as well

## TV Guide
- Guide search has a new **Shows in the guide** list with every airing of a show (past, on now and coming up). Press OK to watch, replay, record or set a reminder
- On catch-up channels you can replay past times even when nothing is listed, an hour at a time
- Better guide matching: names with a frame rate ("BBC One FHD 50FPS"), names in tiny letters or with emoji in front, and matches kept within the right country. If a channel's logo is broken, its other logo is shown
- Smoother scrolling

## Recordings
- **Recordings row on Home:** add your finished recordings as a Home row (Reorder Home Catalogs › Add a row › Saved)
- **Keyword recording:** record every upcoming show on a channel whose title contains a word or phrase, like "college football" on ESPN
- **Rename** a finished recording by holding OK on it
- **Recording compression** (Settings › Live TV › Recordings, Off by default): shrinks finished recordings to HEVC while the TV is idle, to save space
- Recordings of the same show with an extra part in the title ("South Park - City Endings") now go into the show's folder

## Sports
- **Channel checks:** Sports can check a game's channels in the background, put working ones first, and show quality badges (4K/FHD/HD/SD, plus 50/60 fps). A **Recheck** button tries again on the ones that failed
- A game's channel list is now compact rows with quality badges and the playlist name on each row
- **Find Channels** (Fix channel › Find Channels) searches your playlist and guide for one game
- **Watch live channel** after a game is marked Final, for when the broadcast runs into overtime
- Possession and batting icons, team records, and college football Top 25 ranks
- A tidier top bar with a clock, round buttons and a quick **Hide Scores** button
- For each league, choose scheduled events, TV guide listings or both, and hide guide titles you don't want, like radio shows
- An event listed under different names now shows as one card
- The game panel's Events list covers every sport, including injuries and tactical changes

## On Demand
- A playlist picker at the top to choose which playlist's movies and series are shown
- Optional clean-up of movie and series group names, using your Channel Name Cleanup words
- Adult titles stay in a PIN-locked Adult folder in Tidy View. Entering the PIN once unlocks adult content on the whole On Demand page until the app closes
- On Demand is now translated into every app language

## Settings and sync
- **Watch Stats** (Settings › Account, off by default): see what you've watched today, this week and in total, for each profile
- Setup Sync now brings over seek previews and more of this TV's choices when you set up a new TV
- **Adaptive Buffer Limit (Experimental)** for movies and episodes, under Settings › Playback › Buffer & Network
- Start-up and crash reports can be downloaded as a text file from the phone page, so they're easy to attach to a support ticket

## Faster and lighter
- Sports does much less work: games are only refreshed when something changed, channel finding is faster on big playlists, and My Sports scrolls more smoothly
- Movies start sooner: the frame-rate check gives up after 6 seconds instead of 18, then matches the frame rate from the playing video
- Lower memory use for subtitles and artwork on small TVs
- The guide stores less and tidies up more safely when storage is nearly full
- When a provider says "too many requests", catch-up slows down instead of stopping for 5 minutes

## Fixed
- The app no longer closes on TVs with little memory and very big playlists, especially just after opening or with Sports on
- Live TV channels, catch-up and recordings now follow the DNS setting. Before, only movies did
- On Amlogic boxes, 25/50 fps channels play smoothly instead of being shown at 30 fps
- In Multiview, the pane with sound no longer looks darker than the others
- The guide now follows AMOLED Mode and Pure Black Surfaces
- The guide's day labels (Today, Tomorrow…) are now in the app's language
- The red recording dot only shows on the show being recorded, not the next one
- Recordings keep the guide's description, and missing descriptions are filled in
- Channels no longer get another country's guide (like AT TV1 getting Bulgaria's TV1)
- Catch-up links no longer fail right after the one before
- Stalker portals with huge channel lists load in full
- A Live TV channel that was still connecting no longer starts playing over a movie you opened
- Sports scores no longer flash when moving between games, and they stay readable next to the video preview
- A custom movie buffer size is now respected

## Special thanks
- [@ghbarker](https://github.com/ghbarker) (bArKEr)
- Our Discord mods, for keeping the server running and helping everyone out
- Pengu, for helping get Pengu Play's Live TV channels and guide working well with Nuvio + IPTV
- HypoLuxa for suggesting commercial skipping, and [Comskip](https://github.com/erikkaashoek/Comskip) for the detector behind it
