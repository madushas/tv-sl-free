# Free TV 0.4.2

## Playback quality of life

- Persisted a conservative bandwidth estimate so the first zap after launch can
  select an appropriate rendition sooner.
- Remembered the selected audio language per channel across launches.
- Added a 30/60/90-minute sleep timer that stops playback and closes the player.

## Player maintainability

- Extracted channel-number entry and retry timing into pure, unit-tested logic.
- Kept provider capability routing, MediaSession metadata, Free TV branding,
  and the cleaned package identity from v0.4.1.

All persisted preferences contain only local playback settings; no account
tokens, device identifiers, or stream values are stored.
