# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Guide: the poster no longer flashes the guide's own picture before your poster service's one; the channel logo shows until the poster arrives.
- Catch-up: fast-forwarding a replay that you started with Watch from start up to where it was started no longer freezes and restarts the show from the beginning. It carries on from that point, or goes to live if you've caught up with it.
- Modern guide: event channels that take their schedule from the channel name now show their blocks (marked "From channel name"), English event titles are used when the English guide filter is on, empty stretches in a channel's listings show a dimmed "No information" block, and those event blocks no longer offer Reminder, Record or Replay.
- Modern guide: 24/7 channels with no listings show the channel name in the guide row, and the top panel shows the show's description (as in the old guide).
- Low-memory TVs: the remote now comes first while the guide refreshes in the background, and the guide keeps smaller working sets so it uses less memory.
- TV Guide: channels stay visible while provider listings are checked, the guide starts faster from the saved channel list, and updating changes only what actually changed.
- Modern play bar: the TV Guide button now comes before Channels.
- Modern play bar: the poster no longer stands so high above the bar; its bottom now lines up with the bottom of the description line.
- Modern guide: moving Up and Down no longer slides the times around; the times stay put (what's on now stays at the left) and a show that started earlier is just cut off at the left edge.
- Modern guide: the group list no longer stays stuck open after using the ⚙ menu or Live TV display; Left always brings the highlight back into it.
- Modern guide: channel rows now line up with the group list beside them (they sat up to half a row lower), and the top of the guide is a bit tighter so more channels fit.
- Modern look: Background colour "Match theme" now shows the background that goes with your app theme (Arctic Blue theme gets the Arctic Blue background, and so on) instead of plain grey.
- Modern guide: going back through earlier shows now keeps going as you move left (earlier hours load by themselves, up to the channel's catch-up), instead of stopping after one 3-hour step.
- Modern Live TV: the remote's own buttons now work in the guide and channel list like the classic guide: hold Back or press Play/Pause to go back to full screen on what's playing, Stop stops the preview, 0-9 jumps to a channel number, CH+/CH- and Page Up/Down move eight channels, fast-forward/rewind move along the row, Last channel plays the previous one, Menu/Info opens the channel's options, and the remote's Search button opens search.
- Modern guide: OK on a channel or a show on now now follows "Show preview" and "open full screen on select" (the preview first, then full screen), like the classic guide.
- Modern guide: Show program times (start and end under each show) and Mark the playing channel now work in the new look.
- Modern guide and Channels: hold OK on a playlist heading for Rename playlist, guide matching and Update now, and Choose stream is back in the channel options for stations with several copies.

## Rewind Anytime

## Recordings
- Modern Recordings and Downloads: the show list now has more info under each name (channel and latest date, genre, rating and size, plus Recording now / Next tags in Recordings, and total size for downloaded shows). Movies' details card now fills the whole screen height instead of leaving empty space.
- Modern Downloads: a selected downloaded episode now shows its description (when your add-ons have one), like Recordings do.
- Modern Recordings and Downloads: bigger posters in the left list with no channel logo on them, and every movie and show now has the same size details card (full description and cast) with the episodes underneath. A selected recorded episode grows to show its whole description.
- Modern Recordings: Watched, minutes left and the NEW tag now line up at the right edge of every episode row.


## Sports
- Modern Sports: match cards and the game page show each league's normal coloured logo instead of the white cut-out. Coming back from watching highlights (or a game) puts the highlight on the card you were on.
- Sports: scrolling the game list stays responsive, and replay lookups only start for the game you rest on.

## Other
- Low-memory TVs: Home shows your saved rows while slow catalogs load, and posters, artwork and add-on lookups use less memory.
- Movies no longer freeze for a moment at start while stream badges load.
- Going back to On Demand (or the guide) from the side menu after a search now shows the page itself, not the old search.
- Modern search: the tabs decide what's searched, wherever search is opened. Everything now always includes your add-ons' movies & series (the "Include movies & series" switch is gone), and the old "Search from the guide / On Demand shows" switches are hidden in Settings with the Modern look.
- Modern guide: typing a channel number on the remote jumps to that channel again (fixes the failed test build).
