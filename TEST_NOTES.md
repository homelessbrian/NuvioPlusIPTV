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
- Sports scores now load with the app's VPN on (Full app mode): Sports talks to ESPN and our scores service outside the VPN (streams stay inside), and if ESPN still won't answer, scores come from the shared copy instead of an empty page with "HTTP 403". When both fail, the message now says why each one failed

## Other
- Dolby Vision profile 7 videos now play on TVs that can't play profile 7 themselves (they were stuck on "Starting stream"): the app converts them to profile 8.1, like official Nuvio. Choosing "Convert to DV8.1" by hand works too now
- Copy Settings pop-ups (Profile Options and Add Profile) now scroll, with Cancel / Copy Settings always on screen at the bottom; on smaller screens they were cut off below the edge
- New profiles no longer vanish: when signed in, a new profile is added only once the Nuvio account has accepted it, otherwise "Could not create profile. Try again." shows (before, it was added on the TV first and the next refresh from the account could remove it)
- VPN (OpenVPN): the status no longer gets stuck on "Waiting for a verified VPN connection" during long sessions while everything plays; it now sorts itself out without turning protection off and on
- When add-ons don't answer (for example with the VPN on) and only On Demand copies come back, the source list now says so under the source chips, tries the add-ons again once by itself, and then points to Refresh
- VPN (WireGuard): when the VPN server never answers, the VPN card explains that a WireGuard file works on only one device at a time; the VPN page's Setup Sync note says the same
