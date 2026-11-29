# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Guide matching: channels named with a frame rate ("BBC One FHD 50FPS") now match the guide's plain name, and name matches stay within one country (an Austrian "AT| TV1" no longer gets Bulgaria's TV1 listings)
- Channel logos from sites that turned the app away (Wikimedia: many French and other channels) now show, and a logo that can't be loaded falls back to the channel's other one (playlist's or guide's)
- Guide files get 4 minutes to start coming from a busy provider instead of 90 seconds
- Catch-up lookups: when a provider says "too many requests", the lookups slow down instead of all stopping for 5 minutes, and speed back up as it answers
- Guide scrolls more smoothly (less work on every press), and empty "No information" entries are no longer stored (smaller guide database)
- Channels a guide file lists more than once no longer show two shows on at once
- Catch-up channels: OK on an earlier time with nothing listed replays that hour
- Catch-up: the first replay link no longer fails after watching another stream on some providers, and the kind of link a provider answers is remembered after a restart
- Guide search: new "Shows in the guide" button lists every airing of a show (replays, on now, coming up) with channel and time; OK opens its Information to watch, replay, remind or record
- The channel playing shows in Android's media controls and Google Home
- Amlogic boxes (Ugoos and the like): H.264 channels that don't say their frame rate are decoded at the rate the video declares (less judder on 25/50 fps TV)

## Rewind Anytime

## Recordings
- Each recording now shows where its commercial check is up to: waiting, checking now, how many breaks were found, none found, or couldn't check (also in Information)
- Found commercial breaks are marked on the seek bar while a recording plays

## Sports
- Game page channels: every channel shows its frame rate badge (25fps, 30fps too, not only 50/60), and channel names no longer repeat 4K, UHD, 3840P and the like that the badges already show

## Other

- On Demand Tidy View: genres now cover your whole catalog (worked out in seconds from a ready-made genre list), only genres your picked playlist really has are shown, and switching playlists updates them
- Tidy View: a shorter, tidier genre list, each genre card with its own picture, and genres open as their own page with the hero and "Trending (genre) Movies" / "Trending (genre) Series" rows (trending titles first, then the rest)
- Tidy View: director pages show a wide picture from one of their films at the top instead of a cut-off headshot

- Tidy View: titles that already have a poster match now take their genres from it, so they land in the right genre sooner
