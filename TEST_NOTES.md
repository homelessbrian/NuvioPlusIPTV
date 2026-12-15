# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Seek bar previews on video files no longer come up solid black; black ones saved by older versions are replaced when you open the video (thanks bArKEr).
- Modern look: a long show name, time line or channel name that is highlighted in the guide (and the current show's title in the player bar) now slides along to show all of it, like the classic guide, instead of ending in "...".
- Modern guide: the info panel fills its room with description lines and slowly scrolls through a longer description, like the classic guide.
- Modern overlay mode: the Watch now / Record / Backups / Find in Nuvio buttons stay on one line. When they don't all fit, only the highlighted one shows its name and the rest show an icon, so Down always opens the full schedule.
- Modern Live TV: the top buttons now read Guide, then Channels.
- Modern look: no box behind channel logos any more (guide, overlay, lists), so white logos are easy to see.

## Rewind Anytime

## Recordings
- Modern series page (Recordings and Downloads): the top is a big hero with the show's details, and the bottom always shows 4 episodes; scroll for the rest. Each episode is one line (aired, length, size and Watched / NEW line up in columns), and the highlighted episode's description shows in the hero.
- Modern Series rules: bigger hero, with room at the bottom for the next 2 recordings it will make.
- Modern Series rules: the logo beside each coming-up episode (and the rule itself) follows your logo choice, same as the guide.
- Modern Downloads: the size on each episode line up on the right.
- Recordings no longer shows "Recording names could not be refreshed" just because one recording on the network folder can't be read; it only shows when none can.


## Sports
- New Sports setting "Include Hidden Groups" (off by default): turn it on and channels in groups you hid from Live TV can also be found for games. Hidden channels and hidden playlists still stay out. It takes effect at the next channel search.

## Other
- Modern Sports: holding Back while a game plays in the video window now takes it full screen, like in the guide. With nothing playing, Back works as before.
- Modern Sports: the panel on the right now fades softly from one game to the next as you move along the cards, and the game cards fade out into it instead of being cut off hard at its edge.
- Fixed the compile errors that stopped the last test build (episode list sizes on the Modern Recordings page and three icons in overlay mode).
- Modern Sports game page: the Sort · Recheck menu now reliably takes the highlight, even on slower TVs (all new-look menus now keep trying until the highlight is inside).
- Modern Sports (All Events, sport and league pages): while a game plays in the video window, highlighting another game now shows that game's score above the video.
- Modern guide: less empty space between the info panel and the times, to make room for another channel row and less empty space under the last row (rows keep their size).
- Modern guide: the group name over the channel list is gone (◀ opens the groups). Past shows now say the day (e.g. "Mon 14 Dec") instead of just "Earlier" when they aren't today. Back after going into catch-up returns to what's on now and resets the guide, so one tap of ◀ opens the groups again.
- On Demand Tidy View (Directors): a director with no photo on TMDB now gets a round badge with their initials instead of a plain text card. The count is now how many of their films you have (it used to show all the films they ever made). Directors are now ordered by how well known the films you have are, so big names come first.
