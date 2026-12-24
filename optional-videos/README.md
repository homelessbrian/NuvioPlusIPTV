# TV NuTube and Music

The standard TV APK includes both sections. Each profile starts with both switches off.
Enable either section in **Settings → Menu & Features**. The shared account engine
opens when someone visits an enabled section.

## Building

Use the TV project's existing SDK, Go and signing configuration. The first online
build requires Git with sparse checkout support. Gradle checks out the media
engine from [Nuvio One at 54951ad](https://github.com/zoga2o3-ops/Nuvio-One/tree/54951ad0aca957299fea1d38f13b76e08097ff60/mediaservicecore)
under the Gradle user cache, stages a patched copy with the audited upstream
MediaServiceCore fixes in `optional-videos/patches/`, and reuses it on subsequent builds.

```sh
./gradlew :app:assembleFullDebug
```

Alternatively, pass `-PnuvioOneDir=/absolute/path/to/Nuvio-One` for an existing,
trusted checkout at the same revision. The build runs Gradle scripts from that
checkout. Its revision is checked. Use a clean checkout.

The TV app and the media features use the same application ID. Install a debug
APK only on a test profile or emulator. A different signing key can prevent
an in-place update.

## Using the remote

- **NuTube** offers search, subscriptions, history, channels, playlists and live
  streams. Sign-in is optional. Use the settings control on the NuTube page to
  enable a separate Continue Watching row on Home.
- During video playback, press Menu for playback options, Info for the video
  panel, or Down while the controls are hidden. The panel includes chapters,
  related videos and comments. Captions toggles chat during a live stream.
- **Music** offers search, discovery, an account library, local playlists, an
  audio queue, lyrics, music videos, downloads and Party Mode. Under Local,
  choose Files to reach the original personal library and document picker.
- **Keep playing while browsing** is on by default. Starting video pauses music.
  Turn this off under Menu & Features to pause as soon as you leave Music.
- Account selections for Music and NuTube are separate. Signing in or liking
  a track can change the associated remote account. Profile credentials and
  local queues do not belong in IPTV setup backups.

## Additional integrations

The standard catalogue and local music do not require project keys. For
integrations you operate, set the following privately. Never commit credentials.

| Integration | Private build settings |
| --- | --- |
| Last.fm | `LASTFM_API_KEY`, `LASTFM_SECRET` |
| Google Drive uploads | Existing TV `GOOGLE_DRIVE_CLIENT_ID` and `GOOGLE_DRIVE_CLIENT_SECRET` settings |

Values embedded in distributed Android packages can be read by recipients.
Review service credentials and provider terms before distribution. Phone setup,
file export and Party Mode start temporary local HTTP endpoints. Use these on
a trusted network and keep their links private.

## Module boundaries

`optional-videos/kotlin` holds the NuTube UI, account handoff, metadata,
caption and playback support. `music-tv` holds the Music experience and
BitChord sources. Music also uses the shared media engine for its online
catalogue and playback. Removing that engine would require another provider
for those functions. IPTV video URLs do not enter the NuTube player.

The Nuvio One integration uses unofficial interfaces. Playback and sign-in
depend on third-party services and may stop working. This implementation
does not establish permission or endorsement from Google or other providers.
See the [source acknowledgements and licenses](../MEDIA_CREDITS.md).
