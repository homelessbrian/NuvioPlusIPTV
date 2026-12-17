# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV


## Rewind Anytime

## Recordings


## Sports


## Other
- Seek thumbnails now work for downloaded movies and episodes (saved on the TV or a USB drive). Test: play a download, move through it and check the pictures appear over the seek bar; also try one in a network folder.
- Sports › League Networks: holding OK on a network opens its menu again (Watch full screen, other copies, pick a different channel, back to automatic). It used to clear the highlight and do nothing until Back.
- Sports top bar: My Sports, All Events and League Networks now stay put on the left; only the sport icons after them slide along, so those three buttons are never pushed off screen. Test: move right through all the sport icons and check the three stay visible.
- Guide: channel logos (names off) are a bit smaller, and the star, catch-up mark and quality badge sit in fixed spots so they line up on every row.
- Guide: the times now move like the old guide. The guide opens with the left edge on the half hour, shows already under way stay cut off at the left edge, Up/Down never move the times sideways, and Left/Right shift the times by whole half hours only when the next show is off screen. Test: hold Down through a long group, go Right a few shows and back Left, and hold Left on a catch-up channel; the time bar should only ever step by half hours.
- Music: the page no longer leaves a wide empty gap on the left; the Music name, tabs and rows now start the same distance from the edge as Live TV and the other pages. Test: open Music and check the left edge; press Left at the edge to make sure the side menu still opens.
- Sports › My Sports: two rows of games now fit on one screen. The top (highlighted game and its league table, or the video window with Now playing) is shorter, and game cards are smaller everywhere in Sports (five across). The start time now sits on the card itself; under the card is just the day (for other days), a short channel name (no "US (…) |" clutter) and "+N" for your other channels. The game playing in the video window says ▶ PLAYING on its card, and cards fade out at the right edge instead of being cut off. Test: My Sports with and without something playing in the window, scroll down through the rows (the highlighted row goes to the top with the next one under it), and check All Events and a league page with the smaller cards.
- Calendar: shows now have pictures. Week and Agenda get a big banner at the top for the highlighted show (backdrop, title logo, time, channel, what it's about) with Details and More buttons. Week days are picture cards with the time, channel logo and LIVE / watched / recording marks. Month squares show small pictures, past days fade back, and a panel on the right shows the highlighted day plus what's coming next. The Agenda is now rows of picture cards: Coming up, Later and Recently aired (the Recently aired tab: This week and Earlier). Everything follows your accent colour. Test: all three views, move around with the remote (the banner should follow the highlight), OK and long-press OK on cards, the banner's Details and More, Back to the first card, and leave and come back to the Calendar (the highlight should come back to the same card). Also check a game and a show with no pictures.
