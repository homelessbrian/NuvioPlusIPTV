# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Assign EPG: each guide channel now shows its ID (e.g. cnbc.us) next to the guide it comes from, like the phone; the automatically matched channel gets an AUTO tag, and the tags are translated
- Xtream logins on a server with a folder in its address (like TiviMate allows, e.g. http://provider.com/iptv) now work: the folder is kept instead of being cut off
- The guide no longer goes blank after an update when the provider's guide file was only half filled in: if a new guide download suddenly covers less than half the channels, the guide you had is kept (a guide that really got smaller is used after three downloads in a row)
- Guide: Left in an empty group (empty Favorites, a search with no results) now opens the group list, as the screen says
- Older Android 8.0 boxes (some Sony TVs): pictures no longer come up blank, and the guide does less background work so it scrolls more smoothly
- Smoother motion on European 50 Hz channels (1080i sports and the like) on Amlogic boxes that judder because the stream doesn't state its frame rate (by Siffredi84)

## Rewind Anytime

## Recordings
- Where you got to in a recording (resume spot, watched tick) now follows it to your other TVs and phones on the same account; single recordings show "min left" once started
- Recordings of channels that send sound separately can be watched while they record even when the sound starts late (before: "That recording can't be played" for the whole recording). Watch on a recording that only just started now says it's still starting
- Long or back-to-back recordings on Android 14+ TVs no longer get cut off (or close the app) after 6 hours of recording in a day
- Recordings played on this TV can no longer be read by other apps on the same TV

## Sports
- Leagues no longer vanish from Sports when the league list briefly fails to load

## Other
- Remote buttons: the app-button helper (Netflix/YouTube/music buttons) is gone, so fresh installs are no longer blocked on some Google TV boxes; Settings › Remote buttons no longer has the App buttons row
- Dolby Vision: choosing "Convert to DV8.1" yourself now plays in Dolby Vision on boxes where only Auto did before (instead of HDR10)
