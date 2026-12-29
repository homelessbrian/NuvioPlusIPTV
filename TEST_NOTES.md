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
- The guide stays on the current time when you open a group. It used to jump back up to two hours when the first channel was showing a long movie. **Back** also returns the guide to the current time now.

## Sports
- Point Spread, off by default: shows the favorite and the betting line on games, like KC -3.5, and whether the favorite is covering during and after the game. Turn it on in Settings › Live TV & extras › Sports › Watching.

## NuTube and Music
- New NuTube play bar, laid out like YouTube's: like, dislike, subscribe, comments and save to playlist are now buttons on the bar, and quality, speed, audio and loop moved into its gear. The tops of the next videos peek out under the bar. It follows your Nuvio theme.
- In NuTube videos, Down now brings up the play bar (it used to open the side panel). Press Down again for the next videos.

## Settings
- The Usenet page now says that your providers and indexers sync, encrypted, with your playlists. They already did between TVs; the phone app joins in with its next update.
- Your backup channel order now syncs under Behavior and options, the same as on the phone.
- First-time setup: right after signing in, one page asks what you want to set up: IPTV, add-ons, debrid, media servers, NuTube, Music, tracking and Usenet. Pick what you use and skip the rest. If your account is already set up, you go straight to the app.

## Movies, Shows and Home

## From Nuvio 1.2.0-beta.11
- Background Mode for Modern Home and for movie and show pages: keep the normal background, spread a soft blurred picture behind the page, or color it to match the artwork. On Demand keeps your theme's background.
- The modern side menu comes in dark or light glass.
- Opening a title while its trailer plays on Home carries the trailer on into its page.
- Smoother movie and show pages, especially for long-running series, and pictures on Home no longer flash while the next one loads.
- Recent searches no longer crash the app, and DTS-HD and DTS:X sound pass through again in MKV files.
- The audio track you picked stays when the player restarts, and Back from a playback error opens the episode you were on.
- Skip Intro looks again when its service didn't answer the first time.

## Good to know

## Fixed
- The Upcoming row on Home no longer shows when it's turned off, and episodes that aren't out yet stay hidden when Show Unaired Next Up Episodes is off.
- A playlist that's turned off for a profile is no longer used for that profile's backup channels, in the Backups list, when a channel won't play, or for series recordings. Hidden channels and groups still show up as backups.
- Groups locked with a PIN on your phone or another TV stay locked the first time two setups are combined, instead of only one side's locks being kept.
- When a series' episodes can't be loaded, On Demand says so and has a Retry button, instead of saying the provider has no episodes.
- Reminders for shows and games come up whichever profile is in use, not only the one that set them.
- The settings for recognizing openings by their sound are now in every language.

## Thanks
- dwk001, for the playlist step in first-time setup and Point Spread in Sports.
