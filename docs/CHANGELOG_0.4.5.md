# 0.4.5

- Player: D-pad Left closes the right-side options panel (Back still works).
- Zap: the post-tune guide fetch now waits for the first video frame (5 s fallback) instead of a fixed 500 ms delay, so it no longer competes with the zap's own requests.
- HLS chunkless preparation: already the Media3 default (since 1.0.0-alpha02) -> no change.
- Diagnostics: new `peo-replay-summary` row (N of M fetched channels carry replay URLs) to settle whether guests get replay data.
- Version 0.4.5 (code 12).
