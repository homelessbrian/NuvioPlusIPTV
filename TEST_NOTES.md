# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Modern TV Guide: holding Left on a past show now moves back as fast as holding Right moves forward. Holding Left on the show playing now still goes back slowly, so it doesn't fly far into past shows (thanks bArKEr)


## Rewind Anytime

## Recordings

## Sports


## Other
- Music: in rows that mix square covers and wide video pictures, every card is now the same height (video pictures sit at the bottom of the space), so the page no longer jumps up and down as you move along a row
- Music: Home opens at the top with the big picture, Quick picks and Your daily mixes, instead of scrolled down to Jump back in. Rows open at their first card instead of part-scrolled
- NuTube: the top bar's tabs stretch all the way across again instead of stopping halfway, and the first tab's highlight isn't cut off. Down from the tabs goes to the first card. Rows keep the highlight on the left and slide the cards under it, like the other pages, and the first row no longer loads part-scrolled. A little more room under the top bar
- NuTube: video cards show the title on one line (the empty second line is gone) with the channel, views and post time on one line under it. Rows are a little smaller so three rows fit on the screen. Opening NuTube's settings keeps the NuTube page showing behind the panel instead of a black screen
- NuTube and Music now follow Interface size (Settings) all the way through, like the other pages: a bigger size makes cards, rows and text bigger (fewer rows on screen), a smaller size shows more. At the normal size NuTube shows three rows. Music's big picture at the top never grows past its normal size so the rows stay on screen, and the Now Playing artwork shrinks to fit at the biggest sizes
- NuTube player: new play bar in the same style as the Live TV play bar (theme colours, channel picture, title, quality/CC tags, buttons that fit). Left / Right with the bar hidden jumps back / forward 15 seconds (presses add up, shown on a small tag). Up on the bar selects the seek line: 10 seconds a press, faster while held, with a picture of that spot right above the dot, OK jumps, Back stays. New buttons for Captions, Audio (when there's more than one), Quality, Speed, Loop, Next and Details & comments; live videos get Live chat and Chat appearance. The old grey Playback pop-up (Menu button) is gone; Menu now shows the bar
- NuTube player pop-ups (Details & comments, Chat appearance, Captions, Audio, Quality, Speed), the SponsorBlock "skip?" card and the Up next card now use the Modern look and theme colours. Every pop-up takes the remote when it opens and gives it back to the player when it closes
- NuTube player: fixed a mistake that stopped the test app from building (nothing changes on screen)
