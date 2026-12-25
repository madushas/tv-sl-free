# 0.9.1 – TV SL Free: hold-OK channel menu stays open

Patch for a remote-control regression in the Live channel list: holding OK to
open the channel options menu immediately triggered the first focused action
("Watch"), which opened the channel before the menu could be used — so hiding
a channel or adding a favourite by hold-OK was effectively impossible.

## What changed
- The channel options dialog now swallows the remaining key repeats and the
  key-up of the OK press that opened it, until a fresh press starts. The menu
  stays open on the focused first action, and the next OK press works
  normally.
- Handles a lost key-up or a menu opened with the MENU key: a fresh OK press
  still works first time. Also stays correct for remotes sending ENTER or
  NUMPAD_ENTER.

## Verification
- Android TV-sized emulator: hold OK on a Live card opens the options menu
  and it stays open; D-pad down + OK selects "Add to favourites", closes the
  menu and shows the added toast. Build/tests/lint pass for both flavours.

No other user-facing changes; ordinary OK to watch is unchanged.
