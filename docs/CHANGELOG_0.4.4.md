# v0.4.4 — Guide entry, zap breakdown, guest request cuts, replay probe

Status: **not compiled in the authoring sandbox**; to be built and tested on the TV.

## Fixes
- Guide: Right/OK on the rail's Guide item now enters the Guide explicitly (first row's "now" block, else its channel label)
  instead of relying on the geometric focus search, which lost focus straight back to the rail.

## Diagnostics (to find what is slow / why focus bounces)
- Zap is split into phases: link+debounce, load→ready (manifest, first segment, decoder), ready→first frame.
- Live rewind window and how far behind live playback started (`live-window`).
- Focus trace (rail / Guide blocks / content, + gained, − lost) at the bottom of the Diagnostics list.
- `peo-epg-parse` now also counts programmes that carry a replay URL.
- `peo-replay-probe`: once per run, one past programme's manifest is requested without a token and with the guest token;
  only the HTTP status is recorded. Answers whether PEO replay is open to guests.

## PEO guest: fewer requests
- Background lineup refresh no longer calls `by-slug` for every channel (was 19 extra requests); it resolves only channels it
  has never seen. "Refresh channel lineup" still re-resolves everything.
- If a stored stream URL fails, only that channel is re-resolved and the new URL is remembered.

## Internal
- `PeoShow.replayUrl` parsed from the guide payload (`cdnUrl`); not stored or played yet.
- Version 0.4.4 (code 11).
