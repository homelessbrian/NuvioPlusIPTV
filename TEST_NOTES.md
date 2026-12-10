# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV

- Fixed the app crashing on open with very large playlists: matching the guide used far more memory than it needed
- Live TV and Sports use less memory with very large playlists (fewer extra copies of the channel list)
- With two or more guides on a very large playlist, the second guide no longer gets skipped for "Not enough memory": each guide's full channel list is let go once it's matched
- Channels matched by hand (Assign EPG) to another playlist's built-in guide now keep that guide when syncing between the TV and phone apps

## Rewind Anytime

## Recordings


## Sports


## Other

- Hold OK on Favorites or one of your own groups: new "Sort by name (A–Z)" puts that list in A–Z order (you can still move channels afterwards)
