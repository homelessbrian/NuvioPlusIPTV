# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Add-on channel lists: when an add-on doesn't send its full channel list (PenguPlay's "Channels - TV" stopped loading), the app keeps the channels it already got when a later page of the list fails (PenguPlay sends 200 at a time and doesn't answer the next page), asks for today's list if nothing came at all, and the app log now says why an add-on failed (no answer in time, server error and so on)
- On Demand Tidy View: opening a genre now always starts on its Movies row (it used to land on Series when Series finished loading first); directors are only listed when you can see at least two of their films, so a director's page is never empty, and adult-film credits are left out
- On Demand Tidy View: adult content only ever shows in the Adult folder at the end of Genres (never in other genres, Trending or Directors), and that folder only shows while parental controls aren't locking adult content. Adult movies sitting in ordinary groups ("XXX" in the name, or an Adult genre from the provider) count too
- On Demand: the same movie from two playlists shows as one card, also when the playlists name it differently (once both match the same title); with Play Straight from My Provider on, Play asks which copy (and from which playlist) to use, listing every playlist's copy
- On Demand Tidy View: Directors update when new movies come into your VOD (not every 3 days), only looking up the new movies

## Rewind Anytime

## Recordings
- Commercial checks write what they do to the app log: start, pause, carry on, finish, and why a try failed or started over (also a check cut off by the app closing)
- Seek previews hold off while a commercial check is running (except where you seek), so the check gets the box to itself

## Sports

## Other
- Downloads: movies and show folders use your poster provider's posters and the matched poster from On Demand (already-downloaded titles too), instead of grey title cards


