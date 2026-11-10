# v0.3.1 — performance, cleanup, modernisation (no behaviour changes intended)

Status: **compiled and tested**. Both Android TV variants pass unit tests,
assembly, and lint in the current CI task set.

## Performance
- **One Room observer** for the channel table. `channels` and `hiddenChannels` each ran their own identical
  `combine(observeAll, hiddenIds)`; now a single collector feeds both. New cached `lineupIds` (no list rebuild per zap /
  guide open / EPG ensure).
- **JSON streamed straight from the socket** (`decodeFromStream`) instead of `body.string()` → `parseToJsonElement`:
  a 600 KB EPG chunk no longer exists simultaneously as byte[] + String + tree. Malformed JSON on a 2xx is now an explicit
  error (was a silent empty result); empty/204 bodies are detected by `source.exhausted()`.
- **EPG merge reads only enriched rows** (`infoLoaded = 1`) instead of reloading the whole 25-channel × 102 h window on
  every grid refresh. `airingNow()` is `distinctUntilChanged` (most minute-ticks changed nothing).
- **Guide**: hour ruler virtualised (was 102 `Text` nodes composed up front); selecting a programme rewrites one row,
  not every row in the map.
- **Player**: live mode no longer updates position/duration on each 500 ms tick (the banner recomposed twice a second
  for numbers it doesn't show); behind-live bucketed to 5 s. Neighbour link prefetch runs in parallel.
- **Live grid**: favourite-id set precomputed in the ViewModel (was rebuilt per recomposition); clock tick 30 s → 60 s.
- `DeviceTier` computed once per process (was re-queried per player start and per image-loader build); logo fade-in only
  on NORMAL-tier devices (frames matter more than polish on 2 GB sticks).
- Build: English-only resources (`localeFilters`), ParallelGC for Gradle.

## Cleanup / modernisation
- Removed dead legacy code: `ChannelMapper`, `ChannelDto` (superseded by the verified lineup join) and its test,
  `ImageUrls.showLarge`.
- Shared `ui/util/Formatters.kt` (`clock`, `dayTime`, `fmtDuration`) replaces three private copies.
- `stateInUi()` helper replaces eight copies of `stateIn(scope, WhileSubscribed(5_000), …)`.
- Import blocks normalised and unused imports removed (sorted, deduplicated).
- New tests: duration formatting.
