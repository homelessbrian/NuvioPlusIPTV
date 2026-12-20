# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Switching to a backup stream keeps the guide on the channel and group you picked it from, instead of jumping to wherever the backup lives.
- Opening Live TV while the guide is refreshing keeps the listings already on screen instead of blanking them.
- Guide filter menus: the highlight outline is no longer cut off and the names are centered.
- Channels that only say "No scheduled event" now count as having no listings in the Has listings filter.
- Modern Guide keeps going past midnight into tomorrow's shows, and holding Left through catch-up stays quicker. Days other than today show their weekday on the time bar.


## Rewind Anytime

## Recordings

## Sports
- Each team on a game card gets its own color again (both teams were sometimes the same).
- Down from full screen lands on the first Live Today game.
- Smoother scrolling through Sports, with less background work on low-memory boxes.
- The small video on Sports only shows when it's playing a game or something you started from Sports. A regular show from the Guide shows the game spotlight instead, and the PLAYING tag only marks live games.
- Right on the last card of a Sports row stays put instead of jumping to a button above. The big picture and standings update once you stop on a game.


## Other
- Updates: everyone now starts on Stable. Picking Beta in Settings › About › Update channel shows a warning first (several test builds a day, may crash). Going back to Stable offers the last Stable version when it’s safe to. bArKEr’s change. Test: switch to Beta, Cancel once, then confirm; switch back to Stable.
- The Beta warning and the Return to Stable button are translated into every app language.
- Music settings no longer crash when opened before visiting Music for the first time. Your Music settings are kept.
- The Home Live TV preview keeps playing when you open a collection folder.
- Music and NuTube settings are now saved in backups and listed under Profiles & Sync, where each can be shared across profiles or synced.
- NuTube: Back on a paused video hides the controls first, then goes back to NuTube Home.
- Settings > Remote buttons: the boxes now use the same colors as every other settings section instead of brighter ones, and follow your theme.
- On Demand Tidy View: opening the page now puts the highlight on the first title of the first row. Coming back from a title, folder or See all still lands on the card you were on.
- On Demand Tidy View: moving back up through the rows (or coming back from a title) now stops with the row's name showing and the same gap under the top bar as when the page opens, instead of the cards sliding up right under the top buttons.







