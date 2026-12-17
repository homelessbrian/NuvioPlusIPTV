# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV

- Guide (Modern): Left works like the old guide again. A tap of Left on what's on now opens the groups (on every channel) and never goes back into earlier shows; only holding Left on a catch-up channel goes back, and once you're on an earlier show each tap steps back one more. Channels without catch-up can't be moved into past shows at all. Shows from another day now say which day in the info panel and the show menu ("Tue 8:00 PM – 9:00 PM"), the time bar has a tag at midnight ("TOMORROW · FRI", "TODAY"), and the day is back above the channel names ("Today", "Yesterday", the date). When the channel column is narrow (logos only) it uses a shorter date, then the day over the date on two lines, never cut off. Test: tap Left on a few channels with and without catch-up, hold Left back past midnight on a catch-up channel and watch the day above the channels change, and try names off / logos only.

## Rewind Anytime

## Recordings


## Sports


## Other
- Calendar: the banner at the top of the Agenda and Week no longer cuts off; its Details and More buttons now always show (Up from the first row of cards lands on them). The Agenda's rows of cards fade out at the right edge instead of being cut off; the banner has no fade. Test: Agenda and Week, press Up from the top row of cards onto Details / More, and check a show with a long description.
- Calendar: the banner is now exactly the same size on the Agenda and the Week (one line of description on both). Test: switch between Agenda and Week and check the banner doesn't change size.
- Music and NuTube: the highlight now follows your theme instead of white. Buttons, cards, rows and menus get a ring in your Appearance accent colour (the old white button fills are now the darker highlight with that ring), Music's purple accents (switches, selected items, the play button) use your accent too, and the personal-files Music page uses the Modern pill buttons. NuTube's search box border also follows the accent. Test: pick a couple of different themes in Settings › Appearance, then go through Music (Home, Library, Downloads, Settings, Now Playing, Navidrome/WebDAV) and NuTube (rows, search, the player panel).
- Music: card rows scroll like Home. The highlighted card stays at the left and the row slides under it, and moving Down or Up into a row lands on the card you were last on in that row (the first time: the first card), not the one in the middle. Test: from the side menu go down into the featured section, then down into "Music from YouTube" and the other rows; go right along a row, down a row and back up.
