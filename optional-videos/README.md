# Optional Videos for Android TV

The normal build excludes this directory, its resources, native libraries and
MediaServiceCore. The app retains a disabled destination stub. Music,
IPTV and the existing trailer player do not depend on these files.

## Building with Videos

Use a separate, trusted checkout of [Nuvio One](https://github.com/zoga2o3-ops/Nuvio-One)
at commit `54951ad0aca957299fea1d38f13b76e08097ff60`.
The build runs Gradle scripts from that checkout. Use a clean copy. The settings
script checks its commit but cannot validate local modifications.

Use the same SDK and signing configuration as for the TV app and pass the
absolute path to that checkout.

```sh
./gradlew :app:assembleFullDebug -PnuvioOneDir=/path/to/Nuvio-One
```

In Settings open Menu & Features and turn on Videos for the desired profile.
Music has a separate switch. Both start off. Opening Videos loads the engine.
The page can make direct requests to third-party services. Signing in can
update your YouTube history. Account and watch data stay separate from
Nuvio sync. Android app storage can retain engine data between launches.

## Checking a build

Run the app's `testFullDebugUnitTest` task with the same Gradle property.
The focused suites are `com.nuvio.tv.youtube.*`, `MediaBoundaryTest` and
`LiveTvMenuProfilePreferencesTest`.

For an upgrade test use two local profiles with no sync account.

1. Install the optional build. Check that both pages are off, then enable
   Videos for only the first profile and open it.
2. Press Back, choose the second profile and check that Videos is absent.
   Return to the first profile and check that it still appears.
3. Install the normal build over the same data. Check that Videos is absent
   from the sidebar and Menu & Features. Enable Music and play a local track.
4. Browse to Settings. The track should continue until you disable
   **Keep playing while browsing**. Disable Music and check the sidebar again.

## Removing Videos

Omit the `nuvioOneDir` property, including in local Gradle properties. Rebuild.
You can also remove this entire directory and the external checkout. Rebuilding
without the integration does not erase an existing installation's saved data.
To disconnect an account, sign out before removing the feature.

## Scope

This is an experimental integration of Nuvio One's unofficial video client.
It does not use the official embedded player. Upstream interfaces can change
or stop working. This build does not establish authorization from Google.
See [credits, source links and license notices](../MEDIA_CREDITS.md).
