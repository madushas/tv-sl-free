# Free TV 0.4.1

## Performance and diagnostics

- Added in-memory request, cache-hit, revalidation, and zap-to-first-frame metrics.
- Added performance and local storage readouts to the diagnostics screen.
- Centralized cache freshness windows for lineup, guide, image, and link data.

## Playback and device support

- Added Android TV MediaSession metadata for the active live or catch-up programme.
- Added reduced focus animation and glow work on low-tier TV devices.
- Added explicit provider capability flags so shared UI does not depend on engine names.

## Privacy and reliability

- Performance data remains in memory and diagnostics continue to expose redacted
  response shapes only.
- Preserved Free TV package identity, user agent, provider isolation, and clear-HLS
  support for the account-free engine.
