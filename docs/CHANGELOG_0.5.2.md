# 0.5.2 — PEO TV catch-up (replay)

Cause: the PEO guide payload already carries each past programme's own HLS manifest (`cdnUrl`), but the app dropped it, and catch-up was hard-wired to "not offered" (and to Dialog's numeric show ids).

- Guide data: `replayUrl` kept per programme (`EpgEntity.replayUrl`, `EpgEntry.replayUrl`). Room schema 4 -> 5 (auto-migration, one nullable column; favourites/hidden/PIN untouched).
- Availability rule: a programme with a replay manifest is replayable once it has finished (the server only hands manifests out for what the account may replay). Programmes without one show "No catch-up for this programme".
- `ChannelSource.catchupLink(channel, entry)` (was `showId`): Dialog resolves via the show id as before; PEO plays the entry's own manifest as VOD (start/end from the guide).
- Player: replay starts for entries that have a replay URL even without a show id; retry path uses the same entry.
- Sources card for PEO TV mentions replay; `TvProvider.PEO_ACCOUNT.supportsCatchUp = true`.
- Version 0.5.2 (code 16).

Notes
- The Free (guest) engine gets no manifests from the server, so it stays without catch-up.
- Replay manifests are requested with no auth header (like mpv/VLC). If the CDN refuses them, the player error shows the HTTP status.
- Building generates `app/schemas/dev.madusha.sltv.core.db.AppDatabase/5.json`: commit it.
