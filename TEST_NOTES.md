# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Pausing live TV on a TV that's short on space now saves a shorter pause buffer instead of none, and says so when there's no room at all. Channels that only keep the last minute (like CBS News or WION) no longer get stuck on "loading" when you press play after a plain pause: they go straight back to live with a short message
- Manage visibility (groups and channels): Left (hide all) and Right (show all) now ask first, with Cancel highlighted, so one stray press no longer hides everything; Manage visibility opens on the group you picked it from, and saving keeps the highlight where you were instead of jumping back to the top
- Video no longer stays frozen (sound still playing) after going full screen from the Sports video window on some TVs: if the picture stops after moving, the stream quietly restarts, as switching channel up/down did by hand
- Remote buttons: two new actions you can give any button: **Add to / remove from Favorites** (the channel playing, or the highlighted channel in the guide) and **Stop playback**. The remote's Stop button now stops playback in Live TV, the guide's preview, recordings and movies (in movies it used to pause), and Back still works as before
- Remote buttons: a button layout shared from (or backed up on) a newer version no longer resets every button to normal when it uses an action this version doesn't know; only that button is left out
- Manage visibility: hiding the group you're on and saving now moves the highlight to the next group instead of jumping to All channels (by bArKEr)
- Group duplicate channels: hold OK on a station with several copies and pick **Choose stream** to see them all in one list, each checked (working, quality, frame rate); OK still plays the best copy straight away (by bArKEr)
- Search from the guide now looks like a Live TV search: the box says "Search channels & shows", there's no Discover or movie catalogs, and no add-ons are searched in the background, so results come quicker. Searching from On Demand works the same way ("Search On Demand"). If movies & series are switched on for these searches in Live TV settings, or you search from the side menu, it's the full search as before
- Add-on channel lists (like PenguPlay's "Channels - TV") no longer break when the add-on changes: if its address or the list's id changed, the app finds the list again in your installed add-ons, saves it and carries on, keeping your favorites and hidden groups. No more "didn't answer" / "no longer offers" pop-ups that only went away by removing and re-adding the list

## Rewind Anytime

## Recordings
- Network Folder: an optional Away address for the same NAS (for example through Tailscale when you're not home), with a Home / Away switch on the Recordings page. Your current address becomes Home (by bArKEr)

## Sports
- Game page: the "YOUR CHANNELS" heading is no longer cut off by the buttons beside it; Overview's results (a whole UFC/boxing card, a leaderboard) all show and scroll (OK on Overview or Down from the tabs goes into them); weight classes read in full ("Middleweight", not "Midd"); a game with nothing but Overview no longer shows a lone Overview tab that did nothing
- Sports scores now load with the app's VPN on (Full app mode): Sports talks to ESPN and our scores service outside the VPN (streams stay inside), and if ESPN still won't answer, scores come from the shared copy instead of an empty page with "HTTP 403". When both fail, the message now says why each one failed
- Sports uses less data in the background: while nobody is looking at scores (just watching a channel or a movie), the app checks the score list every 5 minutes instead of every minute. Anything you're watching or following stays as fast as before: the Sports page, a game, pinned scores, your teams' games and games with alerts or reminders
- Game Autoplay (Settings › Sports › Watching): OK on a live game can play it straight away, or check up to 1–5 streams first and play the best one that works; Off (the default) works as before. Game pages also get a Watch button (by bArKEr)
- Sports is lighter: league tables load only when you open them (not every followed league at once), My Sports and game pages only fetch the standings they show, and game lists are let go once you leave Sports (by bArKEr)
- The Sports video window now picks up where you left it: leave Sports for Settings or another page while a game plays in the window, and it starts again when you come back, like Live TV's preview (follows Live TV's "Resume last channel in preview"; not when the game has ended, or you watched something else in the meantime)

## Other
- Dolby Vision profile 7 videos now play on TVs that can't play profile 7 themselves (they were stuck on "Starting stream"): the app converts them to profile 8.1, like official Nuvio. Choosing "Convert to DV8.1" by hand works too now
- Copy Settings pop-ups (Profile Options and Add Profile) now scroll, with Cancel / Copy Settings always on screen at the bottom; on smaller screens they were cut off below the edge
- New profiles no longer vanish: when signed in, a new profile is added only once the Nuvio account has accepted it, otherwise "Could not create profile. Try again." shows (before, it was added on the TV first and the next refresh from the account could remove it)
- VPN (OpenVPN): the status no longer gets stuck on "Waiting for a verified VPN connection" during long sessions while everything plays; it now sorts itself out without turning protection off and on
- When add-ons don't answer (for example with the VPN on) and only On Demand copies come back, the source list now says so under the source chips, tries the add-ons again once by itself, and then points to Refresh
- VPN (WireGuard): when the VPN server never answers, the VPN card explains that a WireGuard file works on only one device at a time; the VPN page's Setup Sync note says the same
- Live TV settings: "Open on Last Group" is now "Open Live TV On" with three choices: Last group, Favorites, or Default group (All channels, or your first starred group when All channels is hidden). Favorites falls back to the default group when you have no favorites. Your current choice carries over.
- Downloads (On Demand and add-on/debrid) are now shared by every profile on the TV, like recordings. Each profile still won't see downloads from playlists or groups it hides or has PIN-locked, and keeps its own Continue Watching. Downloads keep going when you switch profiles, and deleting a profile no longer leaves its downloads stuck on the TV. On first open, each profile's existing downloads are merged into one list; if two profiles saved the same title, one copy is kept and the extra file is deleted
- On Demand and add-on/debrid downloads can be saved to your Network Folder, and Move To can move existing downloads there; they play straight from the share with seeking (by bArKEr)
- Search Settings at the top of the Settings menu: type part of a setting's name ("group order", "24-hour clock") and it opens the right page with that setting highlighted; Back returns to your search (by bArKEr)
