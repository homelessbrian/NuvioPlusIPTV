# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Modern Guide: the first Down press right after the Guide opens on a big lineup now moves to row 2, instead of going to the top bar or staying on row 1 (bArKEr's fix).
- Modern Guide: pressing Up or Down quickly no longer stops short. Eight fast presses should move eight rows, including when you change direction mid-burst (bArKEr's fix).
- Modern Guide: lighter scrolling on big playlists and small boxes. The Guide only draws the shows in view and uses less memory while grouping channels at startup. Nothing should look different (bArKEr's changes).
- Guide: holding Left on a catch-up channel now brings each earlier show's start into view, so the highlight never hangs off the left edge (long shows used to scroll back half an hour at a time). The first time on the time bar shows in full instead of being cut off.


## Rewind Anytime

## Recordings
- Recordings: with "Full exit on close" on, leaving the app no longer stops a recording in progress or a copy to a network folder. The app still closes normally when nothing is recording (bArKEr's fix).
- Downloads: a movie download that gets cut off now picks up where it stopped instead of starting over (it retries on its own twice, then you can press Retry). New error messages are English only for now (bArKEr's fix).
- Recordings and Downloads: the space under the top buttons and the space above the bottom edge of the screen are now the same, so the list sits evenly between them.

## Sports
- Modern Sports: Back opens the side menu instead of going to Home. On a game's page, playing a channel in the preview window now moves the highlight up to the window so you can see it (OK on it goes full screen), and the preview keeps playing when you scroll down to the channels.
- My Sports: moving up or down between rows no longer jumps and then slides back (it left a strip of the row above showing and cut off the captions at the bottom); two full rows with their captions fit on screen again (bArKEr's fix).


## Other
- On Demand Tidy View: opening the page now puts the highlight on the first title of the first row. Coming back from a title, folder or See all still lands on the card you were on.
- On Demand Tidy View: moving back up through the rows (or coming back from a title) now stops with the row's name showing and the same gap under the top bar as when the page opens, instead of the cards sliding up right under the top buttons.
- NuTube: the picture no longer goes dark when the play controls open, and the selected button has a clear white outline (bArKEr's fix).
- Music: Back on the Now Playing screen is handled in one place, which should stop Music from closing by itself when a track starts on the Google TV Streamer (bArKEr's fix; not confirmed it's the cause, so please re-check).

- Music: pressing Down (or Up) on a card now always goes to the next row, instead of sometimes jumping along the row to a taller square card (like "The Dress" in Quick picks).

- Card rows: pressing Right on the last card of a row now just stops there instead of jumping up to the top bar or menu (My Sports, All Events, league rows, Highlights, UFC, On Demand Tidy View, episode rows and the Live TV rows on Home). The Calendar already worked this way.

- Music: the Home hero and the Now Playing screen now sit centred as one group (artwork and details together) instead of leaning to one side. The account and settings buttons at the top right are round icons that show their name when you highlight them.

- Music: new "Background play" switch (Settings › Menu & Features, next to "Keep playing while browsing"). When it is on, music keeps playing after you press Home and leave Nuvio. It is off by default, so music still pauses when you leave unless you turn it on.

- Music and NuTube: their settings now open as a drawer from the right, in the same look as the other pages (Music settings: Left/Right change a value; NuTube settings: same options, switches and rows as before). Nothing was removed.

- Settings: new Music and NuTube sections right below Sports. Each one starts with its on/off switch (the same switch as in Menu & Features) followed by all of its options. Music also has Keep playing while browsing and Background play there. The settings button on the Music and NuTube pages still opens the same options as a drawer.

- Guide pop-ups: Fix match (and the other pop-ups opened from a show's menu or the channel options menu: Program info, Schedule a recording, Rename, Channel number, Past shows, Live TV display and the confirm/PIN boxes) now take the highlight the moment they open, even while Fix match is still searching or finds nothing. Before, the highlight could stay on the guide behind them.
- Opening the app: the animated Nuvio intro now stays on its last frame (with the loading spinner) until the app is ready, then fades straight into it. The old "Nuvio + IPTV" loading screen no longer shows up after the animation. Test: open the app from closed.
