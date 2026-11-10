# v0.3.3 — EPG resilience and account coverage

Status: **compiled and tested**. Both Android TV variants pass unit tests,
assembly, and lint in the current CI task set.

## Fixes

- Made the player options panel focusable and resilient while lazy content is
  still being created.
- Added EPG request-size fallback tiers and clearer guide/diagnostic errors.
- Made time and programme parsing tolerate additional backend response shapes
  while rejecting identifier-like timestamps.

## Backend coverage

- Added best-effort stream-slot heartbeats while playing.
- Added bounded server-side logout before local sign-out.
- Added a read-only registered-devices screen.
- Added tolerant live channel category chips.

All imported source was normalized to the Free TV package and branding, with
private probe documents and local identifiers excluded.
