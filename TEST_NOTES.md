# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- "Add channels from an add-on" now gives Pengu Play as the example add-on
- Guide matching now reads channel names written in tiny letters (like "ᴿᴬᵂ ⁶⁰ᶠᵖˢ") and with emoji in front (like "📺 TV: A&E") as plain names, so many more add-on channels (Pengu Play's, for example) get listings from your other guides. The guide matches once more on the next open
- A channel that keeps freezing now reloads once, and if it freezes again within a few minutes it switches to a backup feed for the same channel (needs Switch to a Backup Channel and automatic reconnect on). Before, only live games did this (thanks bArKEr)

## Rewind Anytime

## Recordings
- Skip commercials is now a pop-up like YouTube's "Skip ad": it appears bottom right during a marked break, already highlighted, so just press OK to skip (it's no longer a button in the play bar). It hides while the play bar is open; Back closes the bar and it's highlighted again
- The three commercial settings in Live TV › Recordings are now marked (BETA)
- Recorded tab: single recordings now line up with show folders next to them (the poster, title and text sat a little higher than the folders)

## Sports


## Other
- On Demand Downloads: playing a downloaded movie or episode now saves your place, so it shows in Continue Watching and picks up where you left off. Continue Watching On Demand plays the downloaded copy when you have one (works without the provider)
- Download from a movie or episode (Home, details page): cached torrent sources (⚡) that play through your debrid account in Settings › Debrid now show up and download too, and your provider's On Demand copy is listed there as well (it downloads through On Demand). Before, the list could say "No downloadable sources found" even when Play had plenty
