# 0.6.2 – PlayerViewModel slimming

No behaviour change intended. `PlayerViewModel` 689 → 649 lines; its state stays together because it is tightly coupled.

- `core/player/PlayerHelpers.kt`: `SleepSteps.next`, `SpeedSteps.next` (pure cycles) and `StreamHeartbeat` (start/stop; replaces the inline job and the HEARTBEAT_MS constant).
- `ui/screens/PlaybackErrorText.kt`: `describePlaybackError(c, e)` (was `PlayerViewModel.describe`).
- `PlayerHelpersTest`: unit tests for the two cycles.
- Version 0.6.2 (code 22); README updated to match.
