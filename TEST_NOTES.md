# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Add-on channel lists with their own guide (Stremio's native EPG, like PenguPlay's "Channels - TV") now fill the guide with the add-on's own schedule, matched to each channel exactly; name matching only fills in channels the add-on has no schedule for. Lists added before this pick it up after Update now.

## Rewind Anytime

## Recordings
- Commercial checks are much faster (they use more of the box while nothing is playing), pause where they are when you watch or record something and carry on from there afterwards instead of starting over, and show how far along they are with a percentage and a bar. Recordings from live channels that dropped a few frames are no longer turned away at the end as "Couldn't check".

## Sports

## Other
- On Demand Tidy View opens much faster on big catalogs (it no longer starts over each time something updates in the background), never shows "Nothing to show yet" after you leave and come back mid-load, and genre rows merge copies of a title listed a year apart.
- Tidy View: genre cards are now the genre's name on its own soft colour (following your theme), listed A to Z with Other last; highlighting a director shows who they are at the top (born, where, and their story from TMDB, in your language when TMDB has it). Directors already saved are looked up again in the background.


