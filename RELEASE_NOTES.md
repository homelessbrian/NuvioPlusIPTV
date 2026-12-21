# Nuvio + IPTV 1.2.0

This is the biggest update yet: a complete redesign, two brand new sections (NuTube and Music), and a long list of speed and stability work.

## Highlights
- **A completely new look:** Live TV, Sports, On Demand, Recordings, Downloads, the Calendar, Search and the player are all redesigned to feel like one app, in your theme's colors
- **NuTube:** YouTube inside Nuvio, with your subscriptions, Shorts, live streams, SponsorBlock and downloads
- **Music:** a full music player with your library, mixes, lyrics, music videos, downloads and your own files
- **Faster and more stable:** the app and big playlists open faster, channels tune quicker, scrolling is smoother, and it uses less memory
- **One Downloads page:** movies, shows, NuTube videos and songs together
- **Updated to Nuvio 1.2.0-beta.9**

NuTube and Music start switched off. Turn them on in **Settings › Menu & Features**.

## Good to know before you update
- Updates now come in two kinds: **Stable** (everyone starts here) and **Beta** for frequent test builds. Beta builds can be unstable, so it asks before switching. Change it in **Settings › About › Update channel**
- The new look replaces the old one. If things feel too big or too small, change **Interface size** (Settings › Live TV › Guide Layout), which replaces Guide Size
- The "sync this" switches in Profiles & Sync now apply to your whole account, not just one TV
- Leaving Multiview now plays the pane with the sound in full screen, instead of going back to the guide

## NuTube
- **Subscriptions like YouTube's:** your channels down the side, with most relevant, Shorts and the newest videos
- **Shorts** in their own player: Up and Down move between them, and the next one is already loaded
- **Search** in YouTube's own order, with All, Videos, Shorts, Channels and Live filters
- **Player** with quality, speed, captions, audio languages, chapters, comments, live chat, loop and picture previews on the seek bar
- **SponsorBlock and DeArrow** support
- **Downloads** in the quality you choose, and an optional **Continue Watching** row on Home
- Signing in is optional

## Music
- **Home and Explore** with Quick picks, daily mixes, moods, genres and new releases
- **Library** with your playlists, songs, albums and artists together, including your YouTube Music library when you sign in
- **Now Playing** with lyrics, a queue and music videos
- **Your own music** from the TV, a USB drive, WebDAV or Navidrome
- **Downloads** saved as normal music files: hold OK on a song, album or playlist
- Party Mode, Last.fm, equalizer and sleep timer
- Keeps playing while you browse, and after you leave the app with **Background play** on

## Live TV
- **New guide** with a big info panel, NEW and LIVE tags, softer edges and logos without boxes, plus a simpler **Channels** tab. Choose which one opens first
- **New play bar, overlay and pop-ups:** more one-press buttons, a compact Backups list and a tidier More menu
- **Fix match:** hold OK on a show in the guide to pick the right movie or show when the poster is wrong
- **Guide search** also finds channels by what's on now and in the next day
- **Past shows:** see everything you can replay on a channel, day by day
- **Backup servers** for Xtream logins, used when the main address is down
- **Channel lineup:** use a tidier channel list from an M3U link while still playing through Xtream
- **Sports Hub Only:** keep a playlist out of the guide but let Sports use it
- **Detailed Rows** put the matchup first on event channels
- **Live TV on Home** (off by default): keep a channel playing on the right while you browse

## Sports
- **My Sports** fits two rows of games on screen, with the game you're on and its league table at the top. Finished games tuck away to the left
- **New game pages** with tabs for channels, form, table, players and win chance. Finished games can be watched again from catch-up, your recording, replays or highlights
- **Pick Your Teams** and **Edit League List** pages, with leagues in the order you want
- **Best channel first** puts working, sharper channels at the top, and a game remembers the channel that worked last time
- **Include Hidden Groups:** let Sports use channels you've hidden from Live TV
- Finds more of your channels for games, including teams with dots in their name (N.E.C., A.C. Milan)

## On Demand, Recordings, Downloads and Calendar
- **Tidy View** has its own page, with your best-known directors first
- **Recordings and Downloads** have show and film pages with artwork, descriptions, cast and what you've watched
- **Settings › Downloads:** where movies, videos and songs are saved, and in what quality
- Movie downloads that get cut off pick up where they stopped
- Seek previews work on downloads
- **The Calendar has pictures** and a new Week view, with a banner for the show you're on
- **Back** works like Home on every page: first to the start of the row, then the menu, then Home

## Speed and stability
- The app and Live TV open faster, with much less work in the first minute
- Changing channels comes before background work, so tuning is quicker
- Very big playlists and guides open faster and use less memory
- Low-memory boxes load the guide as you scroll, show Home sooner and free up memory while a movie plays
- Smoother scrolling in the guide, Sports and Home
- Sports finds channels faster and updates scores without redrawing the page
- Multiview starts from the channel you're watching without restarting it, and uses fewer connections
- Streams, stuck reconnects and backup channels recover more reliably
- Your guide stays on screen while it refreshes, and a download that gets cut off no longer replaces it

## More
- **Playback webhooks** (Settings › Integrations): tell Home Assistant when a movie starts, pauses or reaches the credits
- **Profiles & Sync:** the list of choices is in a sensible order, and you can change a whole group at once
- Much more of the app is translated

## From Nuvio 1.2.0-beta.9
- New animated launch screen
- Library statuses like Watching, Completed and Dropped, with a filter
- Better automatic subtitle sync, with a new sync panel in the player
- Movie and show pages open faster and scroll more smoothly, and go straight to the right episode when you come back from the player or open one from the Calendar
- Catalog order and Collections moved to Settings › Content & Discovery
- Better right-to-left layout and subtitles
- Many Trakt, Simkl, MDBList, Usenet, subtitle and player fixes from the Nuvio team

## Fixed
- Fast-forwarding a show you started from the beginning no longer freezes or restarts it when you reach the point where you began
- Leagues you unfollow no longer come back after syncing
- Local stations no longer show a regional game's score while they're showing something else
- When ESPN refuses one league, the others keep updating
- A movie or show watched from both On Demand and your addons shows once in Continue Watching
- Shows no longer appear twice in the Calendar
- "New Episode" no longer shows the night before
- Movies with the same name no longer get each other's posters
- Seek previews are no longer black on some videos
- Movies no longer freeze for a moment at the start while badges load
- Recordings no longer stop when you leave the app with "Full exit on close" on
- Recordings interrupted while being compressed carry on instead of getting stuck
- Recordings no longer shows an error because one file on the network folder can't be read
- Stalker portals that send an empty guide keep the last good one and try again
- HLS channels whose links don't end in .m3u8 now work
- Multiview no longer opens with empty panes on some TVs
- Live TV no longer reopens on an empty search
- Custom groups no longer disappear from their row on Home
- Adaptive Live TV Buffer works on channels with no sound, and no longer keeps changing speed
- A replaced OpenVPN profile now reaches your other devices
- The Google Drive backup is no longer overwritten when Drive can't be read for a moment
- Editing a collection in Vietnamese no longer crashes the app

## Special thanks
- [@ghbarker](https://github.com/ghbarker) (bArKEr)
- [@CiroHoodLove](https://github.com/CiroHoodLove)
- [@dwk001](https://github.com/dwk001)
- [@Jiteshprm](https://github.com/Jiteshprm)
- [Nuvio One](https://github.com/zoga2o3-ops/Nuvio-One) and [BitChord](https://github.com/kushagrasinghx/BitChord), whose work NuTube and Music are built on
- Our Discord mods, for keeping the server running and helping everyone out
