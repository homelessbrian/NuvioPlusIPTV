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
- Guide updates are faster, need less free storage, and carry on when you leave the app
- Big add-on playlists that took half an hour to add now take minutes
- Backup channels are matched better: a copy from another country is only used automatically when nothing closer works
- Channel names use the whole row in the channel list over the video

## Sports
- World Juniors hockey is in Sports, with team crests and group tables
- Games are found in guides written in other languages, such as Hebrew, Arabic, Russian, Greek, Chinese and Japanese
- An open game page keeps looking for add-on streams until 30 minutes after the start
- The side panel says what each of your channels is showing during a game, and the video window says why a channel isn't playing

## Movies, Shows and Home
- TV boxes with 3 GB of memory or more load pictures, scores and stream lists faster

## From Nuvio 1.2.0-beta.10
- Playback that freezes with a full buffer restarts by itself where it was
- Smoother interlaced video when Match Frame Rate is on
- Seeking in some Dolby Vision MKV files no longer freezes on boxes with Dolby's own decoder
- The subtitle you picked stays picked when the player restarts, and audio-synced subtitles stay in sync after resuming
- More openings and endings can be skipped, and the next episode card shows even when the credits are short
- Trailer cards show the add-on's description
- Trakt lists refresh faster, and marking a whole show watched only sends the missing episodes
- No more flicker when opening and leaving a title or a folder
- Slovenian translation completed for Nuvio's own screens

## Good to know
- When two recordings follow each other on one channel, the first gives up its extra time so the second starts on time
- Crash reports now note how much memory was in use during a movie or episode, never what you watched
- Seven settings that were missing from Profiles & Sync are now listed there

## Fixed
- Some episodes, often the first of a season, only showed "Embedded Streams" and skipped your add-ons
- The app could close when reopened during a recording
- The guide could show old and new shows on top of each other during an update
- More videos with blank seek thumbnails
- A locked group lost its lock when you renamed it
- Back from full screen could go to My Sports instead of the game you opened
- Adding a VPN profile could seem to do nothing on TVs without a file picker
- Arabic and Hebrew layout problems in Sports, the guide and the calendar
- Many wrong, missing or oddly quoted translations

## Thanks
- bArKEr
