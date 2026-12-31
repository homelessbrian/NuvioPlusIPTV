# Test build notes

<!--
Public Beta notes: what's changed on dev since the last public Beta (Release Beta to Users). Users read
these, so write them like release notes: short, what's new and what's fixed, no "To test" steps and nothing
internal. The same change goes in PRIVATE_TEST_NOTES.md too, with its "To test" steps. When the "What
changed" box is left empty, the Beta uses this list (headings with nothing under them are left out) and then
removes the lines it used. Lines that went out in a Stable release (Release Stable to Users) are removed
too. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Fixed: going Left from the guide to the groups right after leaving full screen could close the groups again and jump to the Guide button.

## Sports
- Team records also show on the big My Sports card.
- Team records (like 11-5) are back on game cards, in all four card designs: before the game, and in football during and after it too. Football records are hidden while Hide Scores is on.
- Games now have your Sports card design everywhere a poster shows, instead of your guide provider's picture: the guide, the play bar, the overlay, search, Recordings, the Calendar, and Home's channel rows and big picture. Recordings and replays never show the score.

## NuTube and Music
- NuTube videos can play at 2.5× and 3×.

## Settings
- The VPN page shows your VPN's address first, and OK on it opens the full connection details.

## Movies, Shows and Home
- Add Tidy View rows to Home: Trending, Popular and Top Rated movies or series from your own playlists, a row of genre tiles, a row of director tiles, or one genre or director as its own row. In Reorder Home Catalogs, pick Add a row, then On Demand. They work with Tidy View on or off.
- Tidy View opens faster after restarting the app, because the finished page is saved.

## From Nuvio 1.2.0
- Now built on Nuvio 1.2.0, their new Stable. It is the same as the beta.11 you already had.

## Good to know
- The README and release notes are up to date for the next Stable version.

## Fixed
- Torrents now stay inside the VPN when it's set to Full app: they wait until it's connected, and stop if it drops. They could start on your normal connection before. HTTP and HTTP + HTTPS don't cover torrents, and the VPN page now says so.
- The VPN page says clearly that what the VPN protects is blocked when it fails.
- Buttons you changed under Remote buttons work in the TV guide again, and Find a button and Add a button hear your remote.
- Downloads saved on a drive you no longer have, or that was formatted, can be removed from Downloads without plugging that drive in. If the file is still on the drive, it stays there.
- You can save a show that already aired from the guide again: hold OK on it and pick Save to Recordings, on channels with catch-up. It is in Program info too, and Record in Channel options now shows the name of the show it will record.
- These choices now sync between your TV and phone: 24-hour clock, the Favorites, Recently Watched and All Channels groups, playlist headings in groups, episode numbers, and Live TV in search. The first time, the choice already saved in your account is used.
- Movies and shows on devices with less than 2 GB of memory: the buffer now shrinks when memory runs short and grows back when there is room, which may help with short hitches in very large files.
- With Score Delay on, opening the app shows the current score right away instead of an old one until the delay has passed. Changes after that are still delayed.
- Turning Modern Sidebar on or off in Settings no longer jumps back to the top of Settings.
- On Demand movies and series your add-ons don't find, or are slow to answer for, now open on the normal details page with their description and cast, without using Fix match first.
- The guide's shows now run all the way to the edge of the screen, and their fades at the right and bottom are as small as the ones in Sports.
- New titles from your playlists go in their Tidy View genres again, instead of staying in Other.
- Favorites, your own groups and hidden or locked groups you set to "This profile" or "All profiles" are combined between your devices, instead of one device's list replacing the other's.
- How often playlists and guides update now syncs between your devices.

## Thanks
- CoreyHayward, for the VPN connection details.
- CoreyHayward, for showing the current score right away with Score Delay on.
