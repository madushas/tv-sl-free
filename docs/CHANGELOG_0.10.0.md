# 0.10.0 – TV SL Free: Google TV-style visual refresh

A visual refresh of the app, merged onto the 0.9.x feature set: sharper dark
surfaces, rounded cards and pills, a neutral white focus, a top tab bar and a
rebuilt Live and Guide experience.

## What changed
- **Top tab bar:** Live TV, Guide, Search and Settings sit as pill tabs across
  the top with the clock on the right, replacing the fixed left rail. Focus
  and scroll memory, Back-to-tabs and the Guide hand-off are preserved.
- **Live:** a featured programme hero (artwork, title, time and progress) above
  rounded channel cards in horizontal rows, with smaller 132 dp cards.
- **Guide:** returns to a timeline grid with an hour ruler, sticky channel
  labels and programme blocks with a detail panel above. Entering the Guide
  now lands on the live programme at "now" without the horizontal scroll
  running away.
- **Visual language:** 16 dp rounded cards and panels, pill buttons/tabs/chips
  and rounded progress bars; a near-white focus fill/ring with dark ink for
  high-contrast D-pad focus.
- **Colour themes:** all five presets (Aubergine, Midnight OLED, Charcoal,
  Crimson, Cobalt) remain in Settings → Appearance; Aubergine takes the new
  neutral dark surfaces. Every preset keeps the >4.5:1 text/icon and >3:1
  border contrast checks (focus fill included).
- **Kept from 0.9.x:** the hold-OK channel options fix, hardened Search
  debounce, theme selection and all previous 0.8/0.9 behaviour.

## Screenshots
- `docs/screenshots/live.png` — new Live screen (top tabs, hero, channel row)
- `docs/screenshots/guide.png` — new timeline Guide
- `docs/screenshots/settings.png` — Settings with colour theme selection

## Verification
- Full gate: both flavours debug/release APKs, unit tests (including the theme
  palette contrast tests) and both lint targets pass.
- Android TV-sized emulator (1920×1080 @ 320 dpi): Live hero/rows, Guide
  timeline, top-tab navigation, Settings → Appearance theme cycling
  (Midnight OLED verified and returned to Aubergine) and channel focus.
- Real TV (onn. Full HD Streaming Device): new UI navigation, hold-OK channel
  menu persists until a fresh press, add/remove favourite works.
