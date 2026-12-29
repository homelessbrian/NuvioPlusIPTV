# Test build notes

<!--
Public Beta notes: what's changed on dev since the last public Beta (Release Beta to Users). Users read
these, so write them like release notes: short, what's new and what's fixed, no "To test" steps and nothing
internal. The same change goes in PRIVATE_TEST_NOTES.md too, with its "To test" steps. When the "What
changed" box is left empty, the Beta uses this list (headings with nothing under them are left out) and then
removes the lines it used. Lines that went out in a Stable release (Release Stable to Users) are removed
too. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV

## Sports

## NuTube and Music

## Settings

## Movies, Shows and Home

## From Nuvio 1.2.0-beta.11

## Good to know

## Fixed
- The fades at the edges of lists now match in the guide, Channels, Sports, the Calendar and On Demand. They're narrower, so they no longer cover the last shows on very big TVs or dim the channel you're on, and they stay the same size at every Interface size.
- Sports: opening the app no longer pops up "Final" and score alerts for games that ended while it was closed, and a league you turned off is also gone from Home.
- Sports: games still on after midnight Eastern keep updating, and replays and your recording show up when a game ends while its page is open.
- Sports: OK works on the "Record for" row, Up reaches the row of teams you follow after scrolling it, and Left and Right follow the tabs in Arabic and Hebrew.
- Rewind Anytime no longer gives up when a USB drive is slow to wake up.
- Recordings: a recording that can't start or is stopped at once cleans up after itself, a drive pulled out ends the recording in the list, "Tomorrow" is right across New Year, and the 24-hour clock is used everywhere.
- Multiview: more channels start on the first try.
- Channels from an add-on no longer disappear when the add-on is busy and answers with an empty list. A list that really is empty clears after about an hour.
- Assign EPG lists the channels of a guide that is still being loaded.
- A card you remove from Home's Upcoming row stays removed.
- Reminders no longer play a channel from a playlist that's turned off for the profile in use, and the rows on your TV's home screen use the right profile's favorites.
- Pressing Update now or Sync now several times no longer starts the same update over and over.
- NuTube live streams: going back many times quickly no longer loads the rewind again for every press.
- Music: a like and a quick undo reach your account in the right order.
- Music downloads: Right goes back into a list you had scrolled.
- Large channel lists use less memory, and Home, the Calendar and Sports do less work in the background.
- Favorites, hidden channels and your own groups no longer disappear on every device when playlists are left out of sync but favorites are synced. Each device needs this update.
- Setup pages you open on your phone (add-ons, debrid, Usenet, poster service and more) now show the right address when the TV is connected by cable and a VPN is on. They could show the VPN's address, which the phone couldn't open.
- Backup servers for Xtream playlists now sync to your other devices, and are included in backup files. Each device needs this update.
- Edit League List: every league can be turned on or off again. Leagues were stuck on "Following" when you only followed a team that plays there; now "Following" means you follow the whole league, and a league that is on because of a team says which team. Turning one off hides it from All Events; your teams' games stay in My Sports.
- Trakt: signing in uses Trakt's new address, which it requires from February 1, and you're no longer signed out of Trakt when it only has a passing problem.
- When a movie or episode's link has expired, only the same file is opened again, never a different one from the same add-on.
- A new TV no longer replaces your account's add-on list when you add an add-on right after signing in; it's added to the list.
- The setup pages you open on your phone (add-ons, plugins, debrid text, badges, posters and subtitle fonts) now need the code in the address on the TV, so nobody else on your Wi-Fi can open them.
- More Stalker portals play: some write their links in a way that wasn't understood.
- onn 4K Pro: DTS sound no longer makes the picture stall.

## Thanks
- @markroffey for the Rewind Anytime fix.
