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
- The TV guide has a smaller, even gap between channels and between shows, and tiles in the guide and the Channels tab have slightly smaller rounded corners.
- Long channel names keep their endings, so channels that differ only in the last word or number can be told apart.
- Channels from providers that send HLS on .ts links start faster, mostly the second time you open them.

## Sports
- Leagues you follow now send scoring alerts too, not just teams. Basketball, handball, netball and Aussie rules leagues only send the final score; a team you follow still sends every score. Scoring Alerts are off unless you turn them on.
- With **Keep Live TV playing on Home** on, a channel in the Sports video window keeps playing when you go to Home, like the Guide preview.
- Four game card styles to choose from: **Split** (the default), **Gradient**, **Stacked** and **Tiles**. The Sports pages, the Sports rows on Home and the cards on your TV's own home screen all follow the one you pick, and the dark parts follow your theme.
- Scores and the game clock are on the cards now. With Hide Scores on, every style has a version without them that doesn't give away who won.
- Races and golf show the leaders on the card, and fight cards say who is fighting. Events with a real poster keep it.
- A team has the same color on every card, wherever it shows up.
- The first time you open Sports after this update, it shows the four styles so you can pick one. You can change it anytime in Settings, Sports, Match Card Design.

## Settings
- New VPN choice, **App information around the VPN**: when scores, artwork, ratings or trailers don't load through a Full app VPN, they can load over your normal connection. Those sites then see your home address. It's off unless you turn it on, and channels, playlists and add-ons always stay in the VPN.

## Movies, Shows and Home

## From Nuvio 1.2.0-beta.10

## Good to know

## Fixed
- NuTube and Music no longer stop after 30 to 60 seconds because YouTube refuses the video or song. If YouTube still refuses one, it's fetched another way and plays on, up to three times.
- Recording, pause and Rewind Anytime work on channels whose .ts links are really HLS. Recordings of those channels used to save nothing.
- When a game's channel fails, the backup channel shows the game you picked.
- Trailers that YouTube sends as a stream play again.
- Seek thumbnails work better for movies on https links, and slow ones say so instead of showing an empty box.
- The Sports hints say what Hold OK does when the video window is off.
- The app no longer waits for an attached hard drive to spin up before it opens. On a slow drive this could look like a crash.
- Opening a game again shows its add-on streams right away. Each add-on's streams stay until that add-on has answered, so a slow one no longer makes working links disappear.
- When an add-on stream of a game stops working, the app asks that add-on for a new link before it switches to another channel.

## Thanks
- bArKEr
