# 0.5.3 — Rewind TV

- New rail tab **Rewind TV** (replaces Search): channels on the left; the selected channel's replayable past programmes on the right, newest first, grouped by day (Today / Yesterday / weekday). OK plays from the start. Selection follows focus with a 200 ms debounce; the channel's guide is fetched on demand (cached 20 min on PEO).
- Free engine: the tab explains that Rewind TV needs a PEO TV account. Dialog uses its existing catch-up rules (archive window, show ids).
- Player options panel: new **Past programmes** section (last 12 replayable programmes of the current channel); selecting one plays it from the start. Loaded when the panel opens.
- Shared helper `EpgSource.replayable(channel, lineup, limit)` (finished + `CatchUp.availability == Available`), used by both.
- Search removed: `SearchScreen.kt`, `Tab.Search`, `EpgSource.search`, both repository `search()` implementations and the DAO query. No schema change.
- Version 0.5.3 (code 17).

DELETE from your repo: app/src/main/kotlin/dev/madusha/sltv/ui/screens/SearchScreen.kt
