# v0.3.0 — what changed (on top of the real-device-tested v0.2 codebase)

Status: **compiled and tested**. The current CI task set passes for both
`modern` and `universal` debug variants, including unit tests, APK assembly,
and lint.

## Performance / caching (FEATURE_SPECS §7)
- OkHttp **100 MB HTTP cache on the API client only** (never the video client); path-based forced TTLs
  (`CachePolicy`): lineup/packages/profiles/categories/age_ratings/shows-info 24 h, `shows/grid` 6 h,
  images 30 d immutable; live/vod/event links, login/refresh and every POST = `no-store`; errors never cached.
  `Vary` stripped (URLs are per-user; token rotation would otherwise miss).
- Forced refresh = `Cache-Control: no-cache` → conditional GET (ETag) → 304, not a re-download.
- EPG: window −24 h…+78 h **snapped to 6 h boundaries** + **deterministic 25-channel chunks** so URLs repeat and hit
  the cache; per-channel TTL ≈ 24 h persisted via Room coverage (no in-memory-only TTL); prune > 96 h;
  show info merged back after each grid refresh (never lost, never refetched).
- Coil: 100 MB disk cache on its own client (same pool/DNS) + immutable-image interceptor.
- Lineup: `packages ‖ profiles` then `channels ‖ user-channels` in parallel (4 sequential RTTs → 2). TTL 24 h.
- Batch live links: ONE `GET live/channels` per app start fills a 40 s single-use link cache; zaps hit it.
- Settings → Storage: size + Clear cache (HTTP + Coil + EPG + age ratings; keeps favourites/PIN/device id/tokens).
  Sign-out also clears the HTTP cache (per-account data).
- `ResilientDns`: was a **single-thread** executor (parallel lookups queued, 2 s timeouts stacked) → cached daemon pool.
- Guide: one shared horizontal scroller around a `LazyColumn` (was: a `LaunchedEffect` per row syncing scroll on every
  change); blocks virtualised horizontally (±1 viewport, 30-min quantised); sticky channel label via layout-phase offset;
  rows fetch their own EPG when visible.
- Player seek bug: rewind/forward used epoch-ms as a window-relative position. Now `seekBy` / `seekToEpoch(window)`.
- Release builds no longer log request paths.

## Features
- §1.2 silent device re-login when refresh fails (refresh → silent sign-in → login screen), single-flight.
- §2 batch links (+ per-channel status surfaced: "not playable right now (no_rights)").
- §3 **Catch-up**: Guide marks replayable past programmes (⟲), OK plays them; player has VOD controls
  (◀▶ seek, OK pause, speed, back to live); "Watch from the start" for the current programme; availability rules in
  `CatchUp` (timeshiftable ∧ tsHours>0 ∧ finished ∧ within archive ∧ not blocked).
- §4 **shows/info**: description, subtitle, still image, rating, blocked flag; batched ≤ 50, stored once per show id.
  Guide detail panel + player banner use it.
- §5 **Local favourites**: addedAt, newest first, Favourites row/filter on Live and in the player panel, hold-OK toggles,
  pruned on lineup refresh. No `favorites*` endpoint is ever called (unit-tested).
- §6 **Parental PIN** (client-side): PBKDF2-HMAC-SHA256 ×120 000 (pure Kotlin → identical on API 24+), constant-time
  compare, 5 attempts → 30 min lockout (persisted), age-rating limit from cached `age_ratings`, per-channel locks,
  re-lock on leaving the player, PIN required to enter the settings screen, "Forgot PIN" = sign out + reset.
- DB v3 → v4 via **AutoMigration** (favourites/hidden survive).

## UI
- Collapsing icon rail that **overlays** content (no grid reflow), focus-to-switch with debounce; Favourites tab folded
  into Live as a filter (per spec) → 4 tabs.
- Theme tokens (overscan-safe padding, larger small-text sizes), consistent chips/badges/rows/toasts.
- Channel cards: logo, now-playing title + progress bar, favourite/lock icons, focus glow.
- Guide: detail panel with still image, LIVE/CATCH-UP badges, "now" line.
- Player: gradient banner (LIVE / behind-live / CATCH-UP / PAUSED / speed badges, progress, details), channel panel with
  All/★ filter, options panel with real actions (previously the banner chips were unreachable by D-pad).
- Settings: grouped rows, quality as one cycling row, Storage + Parental + Device ID.

## Deliberate deviations from the spec
- **`parental_hidden` channels stay hidden** (never stored). Spec §6 lists them as "always requires PIN"; but a *local*
  PIN anyone can set would then unlock channels the account's own server-side PIN hides. Local parental adds
  age-rating limits and extra channel locks only.
- Not built: pairing (§1.3, backend flow unconfirmed), `limit_token` concurrency heartbeat (contract unclear — the
  token is parsed and kept on `LiveLink`), `rec_quota` gating, ±72 h past EPG (spec fetches −24 h, so replay is limited
  to the last 24 h of programmes even though the archive is deeper).
- §8 (route video via the Dialog uplink) is a network matter, nothing to implement in the app.

## First things to check on device
1. Lineup + logos still load (parallelised; same requests as before).
2. Diagnostics: `epg` calls show `cache`/`304` on the second launch; `live-batch` appears once per launch.
3. A past Guide programme on a timeshift channel plays via catch-up (confirms the `vod/channels/{slug}/shows/{id}` key).
4. If the grid's id key isn't `show_id`, catch-up icons won't appear (mapper reads `show_id`, then `id`).
