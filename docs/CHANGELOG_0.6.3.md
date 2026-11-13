# 0.6.3 – Channel reorder

- Move a channel up or down from its card's options (MENU / long-press options). Only offered on the full lineup, not the Favourites or category views.
- The order is stored locally in a new `channel_order` table (Room v6, auto-migration 5→6; no existing table changes). It is one full ordering, written in a single transaction.
- Applied where the lineup is built, so the Live grid, zapping (Channel Up/Down) and the player's channel panel all follow it.
- Channel numbers (digit entry) are unchanged: ordering never renumbers.
- Settings → "Reset channel order" clears it.
- Tests: `ChannelOrderTest` (apply, move, bounds, numbers).

Note: the order is provider-agnostic local data, like favourites and hidden channels. Ids from a previous engine that are not in the current lineup are ignored.
