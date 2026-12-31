# Nuvio + IPTV 1.2.1

Easier setup, scores right on the game cards, a better NuTube player, and a lot of fixes.

## Highlights
- **First-time setup:** right after signing in, one page asks what you want to connect: IPTV, add-ons, debrid, media servers, NuTube, Music, tracking and Usenet. If your account is already set up, you go straight to the app
- **Scores on game cards,** with four styles to pick from: Split, Gradient, Stacked and Tiles. Your games look the same everywhere, from the guide to Home
- **New NuTube play bar,** laid out like YouTube's
- **On Demand looks like Home,** with the same big picture at the top, and you can put its Trending, genre and director rows on Home
- **Settings in one place:** everything we add to Nuvio is now under **Settings › Live TV & extras**
- **Updated to Nuvio 1.2.0**

## Good to know before you update
- Many settings moved to **Settings › Live TV & extras**. Settings search still finds them under their old names
- **Trakt users:** Trakt is moving to a new sign-in address on February 1, and this version uses it. Update before then to stay connected
- The first time you open Sports, it asks which card style you want. Change it anytime under **Match Card Design**
- With a parental PIN set, locked groups now stay locked in Recordings, Calendar and reminders too, and restoring a backup asks for the PIN
- Automatic backups are now kept inside the app, so uninstalling it removes them
- Setup pages you open on your phone now need the code in the address shown on your TV
- In NuTube videos, **Down** opens the play bar. Press it again for the next videos
- Update all your TVs and phones, so everything syncs the same way

## Live TV
- **Guide:** up to 9 rows on any TV, your choice of time slots, a smaller, even gap between shows, and shows that run to the edge of the screen
- **Move several channels or groups at once:** hold OK, then Reorder channels or Reorder groups
- **Manage groups** and **Manage channels** are in the ⚙ menu
- **Paused TV:** changing channel asks first, so you don't lose your place
- **Backups** finds more copies of a channel, and only uses one from another country when nothing closer works
- **Stalker portals:** pick the box type (MAG200 to MAG524) if your provider only accepts one model, and more portals play
- **VPN:** scores, artwork and trailers can load outside a Full app VPN if they're blocked inside it. It's off by default, and those sites then see your home address. Channels, playlists and add-ons always stay in the VPN
- **VPN details:** see your VPN's address and connection on its page, and what is blocked when it fails
- Changing channels goes to black instead of holding the old picture

## Sports
- **Point Spread** (off by default): the favorite and the betting line on games, and whether the favorite is covering
- **Alerts for Leagues I Follow** (off by default): scoring alerts for every game in a league, not only your teams. Basketball and other high-scoring sports only send the final score
- **Winter sports:** biathlon, alpine and cross-country skiing, ski jumping and more
- **World Juniors hockey,** with team crests and group tables
- **Pick Your Teams** has every league again, including Boxing, MotoGP, Darts, Snooker and WWE
- FIBA, EuroLeague, EuroCup, Liga ACB and non-league football are in All leagues
- **My Sports** splits games into "Live and today" and "Upcoming"
- Team records (like 11-5) show on the game cards
- **All / IPTV / Add-ons** buttons on a game's channel list
- Games are found in guides in more languages, such as Hebrew, Arabic, Russian, Greek, Chinese and Japanese
- Hide Scores covers more places

## NuTube and Music
- **Live streams:** go back in the stream, then jump forward with **Go live**
- **Playback speed** up to 3×
- **Not interested** works on every video
- **Shorts** start almost at once
- **Podcasts** have their own section in your downloads and pick up where you stopped
- **Shuffle all** for downloaded music

## Movies, shows and Home
- **Tidy View rows on Home:** Trending, Popular or Top Rated from your own playlists, or your genres and directors. In **Reorder Home Catalogs**, choose **Add a row**, then On Demand
- **On Demand** follows Home's layout and card size, genres and directors have their own pictures, and Tidy View opens faster
- **Posters** follow your poster service everywhere, or else the add-on highest in your list
- Hold OK on a source to pick the internal or external player just for that one
- **Skip Intro** can recognize openings by their sound (off by default, in Settings › Playback › Skip Segments)
- **Seek thumbnails** can use Seekr's pictures with your own free key (off by default)
- Hide the Download button, or the channel numbers on Home's Live TV rows

## Settings and sync
- **Applies to** on a setting picks who it's for: every profile or just one, every TV or just this one
- More of your setup matches the phone app: NuTube, Music and Usenet settings, Xtream backup servers, update times, and how your groups are set up
- Signing out keeps your Live TV setup, and a different account is asked before syncing

## Speed
- Guide updates are faster and need less free storage, and Favorites show sooner when Live TV opens
- Big add-on playlists that took half an hour to add now take minutes
- Large channel lists use less memory, and small devices free up memory while a movie plays
- Home scrolls more smoothly, and TVs with 3 GB of memory or more load pictures and scores faster
- The app no longer waits for a sleeping hard drive before it opens

## From Nuvio 1.2.0
- **Background Mode** for Home and title pages: a soft blurred backdrop, or a color taken from it
- Dark or light glass for the Modern Sidebar
- A trailer playing on Home carries on when you open the title
- Playback that freezes with a full buffer restarts by itself
- Smoother interlaced video with Match Frame Rate on
- Some Dolby Vision MKV files no longer freeze when you seek, and DTS-HD MA and DTS:X passthrough is fixed for MKV files
- Your subtitle and audio choices are kept when the player restarts
- More openings and endings can be skipped
- Trakt lists refresh faster
- Picking a recent search no longer crashes the app

## Fixed

**Live TV and recordings**
- Favorites, hidden channels and your own groups no longer disappear on every device when playlists are left out of sync
- Favorites and groups set for one profile or all profiles are combined between devices, instead of one list replacing the other
- The guide stays on the current time when you open a group, and the groups no longer close by themselves right after full screen
- Shows that already aired can be saved from the guide again: hold OK, then Save to Recordings
- "Open Live TV On" follows Favorites and Default group again
- Channel up and down, Last Channel and Back do what you expect after a backup channel
- A playlist turned off for a profile is no longer used for its backup channels or reminders
- A bad playlist or guide download no longer replaces a good one, and add-on channels no longer disappear when the add-on is busy
- Back-to-back recordings no longer skip the second show, and recordings cut off by a restart carry on
- Recording, pause and rewind work on channels whose .ts links are really HLS
- Pausing or recording some streams could fill the memory and close the app
- Rewind Anytime no longer gives up when a USB drive is slow to wake up
- Reminders come up whichever profile is in use, and no longer show up hours late
- A locked group keeps its lock when you rename it, and groups locked on either device stay locked the first time they sync
- Possible fix for the green and pink picture on MPEG-2 channels with some Amlogic boxes

**Sports**
- Live games stay on Today and keep updating after midnight
- Opening the app no longer brings up alerts for games that ended while it was closed
- With Score Delay on, you see the current score right away when the app opens
- Edit League List lets you turn any league on or off again, including your teams' leagues
- Games with the USA or Czechia find their add-on streams
- Game streams from add-ons stay listed when you reopen a game, and get a fresh link when they stop

**Movies, NuTube and the rest**
- NuTube and Music no longer stop after 30 to 60 seconds, and NuTube live streams play again
- Buttons you changed under Remote buttons work in the TV guide again
- Pausing or resuming a movie no longer takes two presses of OK
- Some episodes only showed "Embedded Streams" and skipped your add-ons
- An expired link opens the same file again, never a different one
- On Demand titles your add-ons don't find open on the normal details page, and there's a Retry button when a series' episodes don't load
- Downloads on a drive you no longer have can be removed
- You're no longer signed out of Trakt when it only has a passing problem
- Adding an add-on on a new TV no longer replaces your account's add-on list
- DTS sound no longer stalls the picture on the onn 4K Pro
- Torrents stay inside the VPN when it's set to Full app: they wait for it, and stop if it drops
- Setup pages for your phone open when the TV is on a cable with a VPN on
- The app no longer closes when you move quickly through Home, and Up and Down no longer skip buttons at the edge of the screen
- Fewer blank seek thumbnails
- Layout problems in Arabic and Hebrew, and many wrong or missing translations

## Special thanks
- [@dwk001](https://github.com/dwk001), for the playlist step in first-time setup, Point Spread and better college game matching
- [@david325345](https://github.com/david325345), for recognizing openings by sound
- [@CoreyHayward](https://github.com/CoreyHayward) (Corey), for the VPN connection details and showing the current score right away with Score Delay on
- [@markroffey](https://github.com/markroffey), for the Rewind Anytime fix
- [@jbuschini18](https://github.com/jbuschini18), for opening game links without a live playlist
- deirdeezy, who found why USA games missed their add-on streams and sent a fix
