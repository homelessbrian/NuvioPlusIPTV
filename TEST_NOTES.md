# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Multi-view from a playing channel keeps that channel playing in the first box instead of restarting it, and leaving Multi-view keeps the box that has the sound playing full screen. Uses fewer stream connections, which helps accounts with a connection limit. (Thanks bArKEr.) To test on real boxes: full-screen channel → Multi-view → Back; add a second channel, move the sound to it, Back out; also try catch-up and Rewind before and after.
- Modern Guide: going back to the show that's on now shows it from its start (a 12:30 show comes back at 12:30, not 1:00), with the current time still in view. (Thanks bArKEr.)
- Modern Guide: moving through the group list to Search or the toolbar no longer leaves the guide empty when you pass an empty group like Favorites. An empty group now only opens when you press OK on it. (Thanks bArKEr.)


## Rewind Anytime

## Recordings

## Sports
- Modern Sports game page: the video preview stays fully on screen while you scroll the channels and tabs, and the ▶ PLAYING badge stays on the channel you're actually watching. (Thanks bArKEr.)


## Other
- NuTube: if you press Home while the next or previous video is loading, Next and Previous (and Up/Down in Shorts) work again when you come back. (Thanks bArKEr.)
- Music: picking a song from the video queue no longer gets replaced by a slow video lookup for an earlier pick. (Thanks bArKEr.)
- Music: picking a local, USB, WebDAV or Navidrome song from the video queue now plays it instead of sitting paused. (Thanks bArKEr.)
- Music downloads now save as normal music files in the same place as your other downloads, unless you pick a folder of their own ("Save songs to" in Music's ⚙, Settings › Music, the song menu, or Settings › Live TV › Recordings › Downloads). Hold OK on any song for Play / Download. Downloaded songs show first on Music's Local tab, an album's songs grouped under the album, with Play, Move To and Remove; the Drive button uploads them too. Songs downloaded before this update stay where they were and keep playing. To test: download a song and a whole album to a USB drive and to the network folder, play them with the internet off, Move To, Remove an album.
- Music's buttons follow the app's theme: highlighted buttons use the theme's highlight and colour instead of turning white, and picked/playing buttons use the theme colour.
- NuTube videos can be downloaded: a Download button on the NuTube player's bar (and Download in a video card's menu, hold OK) lists the qualities with their sizes. Videos save to the same place as your other downloads unless you pick a folder of their own ("Save YouTube videos to", in the Download menu, NuTube's settings, or Settings › Live TV › Recordings › Downloads, where the main download folder can now be set too). The Downloads page gets a Videos tab with Resume, Play from start, Open channel, Move To and Remove; videos play in NuTube's own player. To test: a long video at 1080p on a USB drive, a picture-folder and the network folder; stopping and restarting a download; a download left overnight (YouTube's link expires: it should say to download again from NuTube).
- NuTube search works like YouTube's: results come in YouTube's own order instead of a long list of channels first. A channel card only shows at the top when you searched for that channel by name. New chips under the search (All, Videos, Shorts, Channels, Live) narrow the results.
- NuTube Subscriptions shows every channel you follow again. The channel list was only showing the first one or two channels; the full A–Z list is back.
- Music settings are the same in both places now: the Music page's ⚙ has "Keep playing while browsing" and "Background play", and Settings › Music has Integrations (Last.fm, music sources, your own server), which opens on the Music page.
- NuTube's Continue Watching row on Home now matches your theme and Nuvio's own Continue Watching cards (theme highlight, theme-coloured progress bar, same corners and title style), with even spacing above and below it. Highlighting a video there shows that video in the big picture at the top (its thumbnail, title, channel and time left) instead of the last movie, and stops that movie's trailer.
- Music Explore tiles look clean on the TV: each mood and genre shows its whole cover as a small square on the right, so the cover's own words are no longer cut in half or covered by the tile name. The faint circle in the tile corner is gone.
- Music search: pressing Down from the top bar now lands on the search bar instead of skipping past it to the filter buttons, and Up from the filter buttons goes back to the search bar.
- Music downloads: songs from an album now save into their own folder named "Artist - Album" (on the TV, a USB drive, a picked folder or the network folder), with each song named by its title. Moving or removing them takes the folder along, and the folder is removed when its last song goes. Songs with no album stay loose in the download folder. Music's "Wi-Fi only" download switch is gone: songs download on any connection, like movies and NuTube videos.
