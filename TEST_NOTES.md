# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Full-screen play bar (fade style): the dark fade behind it is a little darker at every Bar darkness level, so the text stands out more.


## Rewind Anytime

## Recordings

## Sports
- A local station (like WWLP, NBC) no longer shows a regional sports game's score while it's showing something else (the Sharks game on Saturday Night Live). A channel also drops a game's score about 15 minutes after its guide moves on to a non-sports show.


## Other
- Calendar: a show no longer appears twice on different days (e.g. Dexter: Resurrection on Friday and again on Sunday as "tmdb:259909") when it came in under two different ids; it also never shows a raw id like "tmdb:…" as the name.
- Music (TV): now uses the app's theme colours and font, and its top bar matches Calendar and Recordings: round tab buttons on the left, then Now playing, Party, your account, ⚙ and the clock on the right. Integrations moved out of the tab row into ⚙ (Music settings › Integrations). The account page's back button is now a back arrow.
- NuTube (TV): now uses the app's theme colours, and its top bar matches the other pages: the tabs are round buttons on the left (the one you're on shows its name), then Search, your account, ⚙ and the clock. The YouTube logo, big title and bug button are gone; Send debug report is now at the bottom of NuTube's ⚙ panel.
