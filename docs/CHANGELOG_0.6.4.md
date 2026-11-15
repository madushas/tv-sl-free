# 0.6.4 – Hide from the player, flip strip, sleep until show ends, stream health

## Fix: no way to hide a channel from the player
- Hiding was reachable only from a Live card's options (MENU key on the card). The player had no hide action, and Settings could only restore channels. Added **Hide this channel** to the player's MENU (under a "Channel" section). It hides the channel being watched and moves to the next visible one.

## New
- **Channel flip strip:** Up/Down now shows the two channels either side of the new one, with what's on now, for about 4 s.
- **Sleep until this programme ends:** a new step in the sleep cycle. It uses the end time of the programme now on air, and is skipped when there is no end time.
- **Stream health:** each failed live-playback attempt is counted per channel in a local table (`channel_health`, Room v7, auto-migration 6→7). Channels with three or more failures show a warning icon on their card. Settings → Clear stream health resets the counts. Only a counter and a timestamp are stored: no URLs, tokens or payloads.

## Tests
- `PlayerHelpersTest` updated for the new sleep step.

## Files
- New: `core/db` (ChannelHealthEntity, ChannelHealthDao), `StreamHealthRepository` in `core/data/ChannelPrefs.kt`.
- Changed: `AppDatabase` (v7), `AppContainer`, `PlayerHelpers.kt`, `PlayerViewModel.kt`, `PlayerScreen.kt`, `ChannelCard.kt`, `LiveScreen.kt`, `SettingsScreen.kt`, `PlayerHelpersTest.kt`, `FEATURES.md`, `README.md`, `app/build.gradle.kts` (0.6.4, code 24).
