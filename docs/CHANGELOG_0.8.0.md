# 0.8.0 – TV SL Free: new look, faster browsing, favourites on OK

A full interface refresh. The sharp dark purple-and-gold theme, a fixed
named side rail and one-line channel/programme information replace the old
blue-and-coral layout. The application id, deep-link scheme and Keystore
aliases are unchanged, so upgrades keep their data and sign-in.

## New look
- **Fixed rail:** every destination is named (Live TV, Guide, Search,
  Settings); Sources & accounts lives inside Settings, so the rail stays four
  clear stops. Rail items fit longer Sinhala/Tamil labels.
- **Focused-channel header:** while one card is focused, the top of Live shows
  that channel's logo, number, name, current programme and progress, so the
  cards themselves stay quiet and readable from the sofa.
- **Sharp dark theme:** deep aubergine surfaces, gold focus/accent fills and
  coral "live" marks; hairline borders meet 3:1 contrast against every surface.
  Amber warnings stay distinct from gold focus.
- **New controls:** square `AppButton` and `AppListItem` replace the pill
  controls; auth screens share one scaffold.
- **Settings two-pane layout:** six categories (TV source, Playback, Channels,
  Reminders, Storage, About) put each set of controls one column away.
- **Guide rewrite:** channels on the left, the selected channel's programmes on
  the right (yesterday's replays through upcoming shows), a detail panel above
  and a reminder action per row. Opens at "now" and stays where you scroll when
  fresh guide data arrives.
- **Favourites panel on OK:** while watching live, OK opens a nine-tile grid of
  favourites (spare slots fill with the rest of the lineup). Picking a channel
  tunes it; picking the one already playing shows its programme details.
  Long-press on Live cards still adds/removes favourites and opens options.
- **Resume last channel:** enabled by default on a fresh install; turning it
  off in Settings returns to the previous start-on-Home behaviour.
- **Icon, banner and splash refresh:** the app assets match the new palette
  and wordmark.

## Removed or moved
- **Rewind TV tab** is gone; catch-up stays reachable from the Guide, the
  player's *Past programmes* panel and Search.
- **Hide this channel** moved out of the player menu; it stays on a Live card's
  options (hold OK, or MENU).
- **Continue watching / favourites rows** on Live are replaced by resuming
  the last channel and the OK favourites panel.

## Fixes since 0.7.0
- Search keeps the previous results while the next query is typed, survives a
  failed guide read and clears its "Searching…" state in every case.
- Cancelling the last programme reminder keeps Settings on Reminders instead of
  jumping to TV source.
- Retry on the player's "no channels" error restarts the tune instead of doing
  nothing; Back from a resumed channel returns to Live.
- Player ignores OK while an error overlay is up.
- Resume-last-channel with a non-Live tab now lands on Live when you leave the
  player.

## Tests and verification
- Unit tests: 104 passing (`:app:testModernDebugUnitTest`), including new
  `FavouriteNineTest` and `GuideAnchorTest`; both flavours assemble and lint
  clean; signed `modern` and `universal` release APKs build.
- Verified in the Android TV-sized emulator: Live, Guide (open-at-now, focus,
  detail panel, reminder set/remove), Settings categories, Sources, PEO and
  Dialog login screens, Search.
- Verified on an onn. Full HD Streaming Device (Android 14): install over
  0.7.0, Live with logos, channel playback, player banner/options, OK
  favourites panel, flip strip, Search, Settings, Sources, Watch Next row on
  the Google TV launcher. This release was **not** exhaustively device-tested:
  catch-up playback, the system Live-tab input, captions, picture-in-picture,
  HDMI passthrough and Sinhala/Tamil visual fit still deserve a check on a TV.

## Files
- See the git range `v0.7.0..v0.8.0`: 38 files changed under `app/src/main`,
  plus `README.md`, `FEATURES.md`, `docs/screenshots/live.png` and
  `app/build.gradle.kts` (0.8.0, code 26).
