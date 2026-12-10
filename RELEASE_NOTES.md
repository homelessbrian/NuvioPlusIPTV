# Nuvio + IPTV 1.2.0-beta.6.1

## Hotfix 2

### Fixed
- The app no longer crashes on open with very big playlists while it matches the guide
- Live TV and Sports use much less memory with big playlists, so a second guide now fits on small TVs

---

## From 1.2.0-beta.6.1

### Fixed
- Favorites and your own groups follow Name/Number sort again. If you move a channel in one by hand, that list keeps your order
- Channels that use newer Kodi DRM lines now also play in playlists you added before the last update
- Multiview opened from the play bar while watching a game's add-on stream keeps that stream in the first pane, instead of stopping and leaving the panes empty
- Opening the app while a movie or episode is playing no longer makes the video stall
- Finished recordings no longer show as failed the next time the app starts, and a recording deleted while it's recording stays deleted
- Channels you matched by hand to a playlist's built-in guide keep that guide on your other devices after syncing, instead of showing a blank guide

### Also new
- **Sort by name (A–Z):** hold OK on Favorites or one of your own groups to put it in A–Z order
- **Remove from Home:** hold OK on an On Demand card on Home to remove it, or remove it from Continue Watching
- Uses less memory and starts up smoother, with fewer crashes on low-memory boxes with big playlists
- Multiview and Sports: what's picked or playing is filled with your theme color, so it no longer looks like the remote's highlight
- Updated to Nuvio 1.2.0-beta.6: rebuilt Trakt sync, library badges on Home cards, descriptions on premiere cards, subtitle fixes and several crash fixes

---

## Everything from 1.2.0-beta.5.1

### Highlights
- **Now on iPhone and iPad:** Corey has brought Nuvio + IPTV to iOS, and his latest build is up to date with the Android phone app. It uses the same Nuvio account sync, so your TV setup comes with you. Get it from [Corey's latest release](https://github.com/CoreyHayward/NuvioPlusIPTV-IOS/releases/latest)
- **Profiles & Sync:** profiles, sync and backups now live on one page under Settings › Account. You can also choose, setting by setting, what's shared between profiles and what syncs to your other devices. Live TV keeps one **Sync & backups** row that opens it
- **Search Settings:** find any setting from the top of Settings and jump straight to it
- **One Calendar:** Nuvio's new Calendar (Agenda and Month views) with everything from ours built in: games, shows in your guide, recordings and reminders
- **Backup Channels for series recordings:** when catch-up fails for a series episode, it's saved from the same channel in another playlist instead. Copies are found automatically, and **Backup Channels** in the series menu lets you untick any or turn it off
- **Game Autoplay** (Settings › Sports › Watching): pick a game and it starts playing right away, with an option to check the streams first. Game pages also get a **Watch** button
- **Network folder Home and Away addresses:** add a second address (like Tailscale) for when you're away from home. On Demand and debrid downloads can be saved to the network folder too

### Live TV
- **Choose stream:** with Group duplicate channels on, hold OK on a channel to pick any of its copies, with quality badges. OK still plays the best copy
- **Open Live TV On:** start on your last group, Favorites or the default group
- **Catch-up format** for each playlist: Automatic, Always HLS or Always TS
- **Live TV search results** as Cards, a List with full names, or Posters, and your choice is remembered
- **Recently Watched:** hold OK on a channel to remove it, or on the group to clear it
- Remote buttons: new **Add to Favorites** and **Stop playback** actions, and the remote's Stop button now stops playback
- **Assign EPG** shows each guide's channel IDs and marks the one in use
- Backups now find copies of a channel even when playlists space its name differently ("itv1" and "itv 1")
- Playlists that use newer Kodi DRM lines now play
- The pause buffer gets shorter when space runs low and tells you when there's no room

### Recordings and downloads
- Where you got to in a recording (and its watched tick) syncs across your TVs and phones, and single recordings show how many minutes are left
- Downloads are shared by every profile on the TV, like recordings. Hidden and PIN-locked playlists stay hidden on each profile
- **Move To:** move saved movies and episodes to another folder, USB stick or drive
- Downloaded shows from add-ons use the show's poster instead of an episode picture

### Sports
- Follow or unfollow every league in a sport, or in your search results, at once
- Finding games in very big guides is about 4 times faster
- The score bar and game info now show on add-on streams and channels with no guide
- No alerts for the game you're already watching, and goal pop-ups only for low-scoring sports
- The video window picks its channel back up when you return to Sports
- Added the CONCACAF W Championship

### Look and languages
- Nuvio + IPTV's own screens are now translated into Albanian, Bengali, Bosnian, Bulgarian, Croatian, Danish, European Portuguese, Greek, Hindi, Hungarian, Lithuanian, Norwegian, Romanian, Serbian, Slovak, Slovenian, Swedish and Tamil, and the gaps in every other language are filled
- Clearer highlights on title pages: a ring shows where you are, the theme color shows what's chosen
- Each profile keeps its own Menu & Features choices (Keep Matched profiles still share them)
- Lighter guide and pictures on Android 8.0 boxes

### From Nuvio 1.2.0-beta.5
- Nuvio's new episode Calendar, now merged with ours
- Premieres of series in your library show in Continue Watching
- Many player, Usenet, subtitle and translation fixes from the Nuvio team

### Fixed
- Fresh installs no longer fail with "App not installed" on some Google TV boxes. To fix this, the remote's app buttons (Netflix, YouTube and so on) can no longer be changed inside Nuvio
- Xtream servers with a folder in their address (like http://host/iptv) now work
- Sports scores load with the app's VPN on, and in countries where they failed with "HTTP 403"
- Add-on channel lists keep working when the add-on changes its address, instead of failing until removed and re-added
- Search from the guide and On Demand only searches channels and On Demand, without Discover or movie catalogs
- A half-finished guide file from your provider no longer wipes your guide
- Sports leagues no longer disappear when the league list fails to load
- Sports channel checks no longer use more connections than your IPTV account allows, and timed-out streams get longer on Recheck
- Long recordings no longer stop after a daily time limit on newer Android versions
- Recordings whose sound starts late can be played
- Dolby Vision profile 7 videos no longer get stuck on "Starting stream" on TVs that can't play DV7
- Favorite channels stay when their group is hidden, and moving channels in Favorites and your own groups works again
- Hiding or removing a copied channel no longer removes its other copies
- New profiles no longer disappear, and Copy Settings pop-ups scroll with Cancel and Copy always on screen
- Sync never wipes groups or favorites when a list is missing, and the first sync on a new TV combines both sides. A backup is made automatically before a risky sync
- The "recording is using a connection" message shows once instead of on every channel change, and the REC mark fades after 5 seconds
- VPN: the OpenVPN status recovers by itself, the full-app WireGuard VPN can no longer crash the app, and profiles can be imported with your own file manager on TVs without a file picker
- HDR channels no longer look dark in Multiview
- Catch-up no longer sticks to the slower link kind after one failed replay
- The pause buffer goes back to live with a message when a channel stops sending, instead of a dead resume
- Smoother playback on H.264 channels whose frame rate wasn't detected
- The guide's Match Theme backdrop keeps your theme colors with AMOLED Mode
- Left from an empty guide group goes to the groups list, and video no longer freezes after full screen in Sports
- No more false "Conversion cancelled" message when deleting recordings being optimized

## Special thanks
- [@ghbarker](https://github.com/ghbarker) (bArKEr)
- [@CoreyHayward](https://github.com/CoreyHayward) (Corey), for the iPhone and iPad version
- [@dwk001](https://github.com/dwk001)
- [@Siffredi84](https://github.com/Siffredi84)
- [@tacodong](https://github.com/tacodong)
- Our Discord mods, for keeping the server running and helping everyone out
