# v0.3.2 — build compatibility and cleanup

Status: **compiled and tested**. Both Android TV variants pass unit tests,
assembly, and lint in the current CI task set.

## Build compatibility

- Removed the remaining duplicate imports left by the v0.3.1 archive
  normalization.
- Retained the verified `distinctUntilChanged` import in `EpgRepository`.
- Retained Compose key handling for the pinned Compose 1.12 API without
  relying on the removed native event bridge.
- Preserved the Free TV package, branding, local-only configuration rules,
  and sensitive-document cleanup from the previous release.
