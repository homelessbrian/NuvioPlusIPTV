# Playback webhooks on Android TV

Open **Settings → Integrations → Playback webhooks**. Enter the webhook URL, save it, and select **Test webhook**. Check that your receiver gets a `webhook_test` event before turning on **Send playback events**. A successful test means the receiver returned HTTP 2xx. Check your automation separately.

The destination and switches are local to this TV and apply to all its profiles. Treat the URL as a password. Replacing it turns playback events off until you enable them again. Clear the URL to disconnect. Titles, episode details, channel names, positions and chapter names may reveal viewing activity.

For [Home Assistant](https://www.home-assistant.io/triggers/webhook/), create a webhook trigger that accepts POST. Keep local-only access enabled for a local receiver. Use HTTPS, or HTTP on a trusted LAN with a private IPv4 address, `.local` or `.home.arpa` hostname. If VPN protection blocks access, check LAN access in the VPN settings. The TV must be able to reach the receiver.

## Events

| Event | When it fires |
| --- | --- |
| `webhook_test` | Explicit test with no viewing details |
| `playback_started` | A supported item starts playing |
| `playback_paused` / `playback_resumed` | Pause and subsequent playback. Buffering alone does not pause lighting. |
| `chapter_changed` | Playback enters a different known chapter, including after a seek |
| `credits_started` | Playback enters a recognized credits chapter or ending interval |
| `episode_changed` | The same player advances to another episode with continuous playback enabled |
| `playback_finished` | Natural completion, including a pending autoplay that fails to advance within 30 seconds |
| `playback_stopped` | The active item is stopped before completion |

Movies and episodes are enabled by default once you opt in. Live TV is optional. Guide previews and Multiview are excluded. External players are outside the app's playback session. Some sources have no usable chapters or credits markers. Chapter information can arrive after playback starts. A missing marker never triggers a percentage-based guess. If you want the lights to stay dim between episodes, only act on `credits_started` for movies.

## Example request body

```json
{
  "event": "playback_started",
  "reason": null,
  "content_type": "movie",
  "title": "Example movie",
  "series_title": null,
  "season": null,
  "episode": null,
  "channel_name": null,
  "position_ms": 0,
  "duration_ms": 10015209,
  "chapter": {
    "index": 0,
    "title": "Opening",
    "type": "content",
    "start_ms": 0,
    "end_ms": 420000
  },
  "timestamp": "2026-12-07T16:50:00Z"
}
```

Use `trigger.json.event` and `trigger.json.content_type` in Home Assistant. Content types are `movie`, `episode` and `live_tv`. Unknown duration is zero. A missing chapter is null. The chapter index starts at zero. End events use `reason` values `ended` or `stopped`.

For movie lighting, filter for `movie`. Dim on start or resume and restore on pause, stop, finish or credits. A receiver that should stay bright when resuming during credits can also check `chapter.type` when chapter details are enabled.

Delivery is best effort. The app posts JSON in order on a background worker with a short timeout. It discards stale or excess events, does not follow redirects and does not persist undelivered events across restarts. A crash, lost connection or power failure can prevent delivery of the final event.
