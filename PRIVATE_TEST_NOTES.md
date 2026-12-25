# Private test build notes

<!--
Private test notes: what's changed on dev since the last private test build (Build Private Test
App). Every change gets the same line here AND in TEST_NOTES.md. When the "What changed" box is
left empty, the private test build uses this list (headings with nothing under them are left out)
and then removes the lines it used, so the next one only shows what's new since. Typing in the box
uses the box instead and leaves this file alone.
-->

## Live TV

## Rewind Anytime

## Recordings

## Sports

## Other
- Up and Down no longer jump over buttons at the edge of the screen. Fixed in: Pick Your Teams (Follow every game, the league row, short rows of teams), Edit League List, the All leagues list, a game page's Line-ups and Full table buttons, Calendar's Month view (the ‹ › buttons), Recordings and Downloads (Watch / Stop / Cancel at the top while something records or downloads), Live TV results in Search, Music (Show all in Search, short rows in Explore, Navidrome and WebDAV pages) and a NuTube channel's Subscribe button. To test: in Pick Your Teams go down and up one press at a time on Tennis, Wrestling and NFL, and on the other pages check that every button can be reached with Up and Down.
- Playback › Up Next: "Are You Still Watching?" now always shows. It is greyed out, with a note, while Auto-play Next Episode is off.
- Building the app gets more memory, because the last test build took twice as long as usual. Nothing changes in the app.
- Sports › All leagues: leagues like FIBA, EuroLeague, EuroCup, Liga ACB and non-league football are now listed, so you can hold OK to pin them. NBL (Australia) has its flag.
- My Sports: leagues you follow no longer go missing from the row at the bottom when the page opens quickly.
- Guide: "Program info" and "Fix match" now have icons in the menu you get when you hold OK on a show.
