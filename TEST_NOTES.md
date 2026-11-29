# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Add-on channel lists (PenguPlay's "Channels - TV" and others): the whole list loads, not just the first 200 channels, and the add-on's own guide covers every channel, page by page. Requests to add-ons on the internet are spaced out to stay under their limits (PenguPlay allows 15 a minute), so a big list can take a few minutes to update in the background; tuning a channel never waits. If an add-on says it's being asked too often, the app waits and carries on; any other failed request is tried once more, and a page that still fails keeps everything read before it. Add-ons that offer bigger pages ("limit") are asked for 2,000 channels at a time, so they load in a few requests. The app log says why an add-on failed
- On Demand Tidy View: opening a genre now always starts on its Movies row (it used to land on Series when Series finished loading first); directors are only listed when you can see at least two of their films, so a director's page is never empty, and adult-film credits are left out
- On Demand Tidy View: adult content only ever shows in the Adult folder at the end of Genres (never in other genres, Trending or Directors), and with a parental PIN set (and Lock Adult Content on) the Adult card shows at the end of Genres with a lock and no picture: OK asks for the PIN, and the right PIN opens it and shows adult groups on the normal On Demand page too, until the app is closed. Adult movies sitting in ordinary groups ("XXX" in the name, or an Adult genre from the provider) count too
- On Demand: the same movie from two playlists shows as one card, also when the playlists name it differently (once both match the same title); with Play Straight from My Provider on, Play asks which copy (and from which playlist) to use, listing every playlist's copy
- On Demand Tidy View: Directors update when new movies come into your VOD (not every 3 days), only looking up the new movies
- Movies: with frame rate matching on, a movie no longer waits up to 18 seconds before starting when the frame-rate check gets no answer from the source; it waits at most 6 seconds, then starts and matches the frame rate from the playing video

## Rewind Anytime

## Recordings
- Commercial checks fill gaps in provider markers and keep the provider’s timing for breaks it already marked
- Commercial check progress no longer jumps back to 0% while the station logo is being learned: the recording card shows how much has been looked at, then the percentage bar runs
- Commercial checks write what they do to the app log: start, pause, carry on, finish, and why a try failed or started over (also a check cut off by the app closing)
- Seek previews hold off while a commercial check is running (except where you seek), so the check gets the box to itself

## Sports
- Game page: picking a channel while its quality is still being checked starts it within about a second (the row says STARTING…), instead of waiting for the check to finish
- Game page: Back from watching puts the highlight on the channel you were watching, not the top of the list
- Channel checks pause while Live TV is full screen and carry on when you come out, so they no longer cause a short stutter
- Channel checks give add-on channels more time and try links that don't say what kind of stream they are as HLS/DASH like the player; the count only counts channels found broken ("12 of 13 working · 3 not checked")
- Game panel over the video: Top Players no longer closes the app
- Game panel: with Score Delay on, every tab shows straight away and says it's catching up, then fills in as soon as the delay allows (it used to show only Events for a minute or more); the full game page also fills in sooner
- Game panel: the Events list (every basket in basketball) only draws the rows on screen and a refresh only adds the new plays, so the video no longer stutters while it loads; live games also skip reading highlight videos they don't use

## Other
- VPN profiles: new "Allow LAN access" switch (off by default) so a stream from a server on your home network (e.g. local AIOStreams) connects directly instead of through the VPN; internet streams still follow your VPN setting
- Downloads: movies and show folders use your poster provider's posters and the matched poster from On Demand (already-downloaded titles too), instead of grey title cards


