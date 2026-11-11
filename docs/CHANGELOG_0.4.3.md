# v0.4.3 — remote keys work again

Status: **not compiled in the authoring sandbox**; to be built and tested on the TV.

## Fixes

- Player: D-pad (zap, channel list, options), OK, number keys, MENU/INFO/GUIDE and media keys did nothing.
  Cause: key handling compared `event.key.keyCode.toInt()` with Android `KEYCODE_*`; Compose's `Key.keyCode`
  is a packed Long, so the comparison never matched. Introduced in 0.3.2 as a workaround for a bad
  `nativeKeyEvent` import.
- PIN pad: digit and delete keys now register.
- Channel cards: MENU opens the channel options again.

## Changes

- New `ui/util/Keys.kt` with `KeyEvent.androidKeyCode` (reads `nativeKeyEvent.keyCode`); the three call sites use it.
- Version 0.4.3 (code 10).
