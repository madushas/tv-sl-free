# v0.4.0 — provider switching and PEO TV Free

This release adds a second provider engine while preserving the existing
Dialog Play / UniqTV experience.

## Added

- Added provider-isolated channel and EPG interfaces.
- Added account-free PEO TV Free with guest sessions and cached public lineup.
- Added clear HLS playback for PEO channels.
- Added lazy, throttled PEO programme-guide loading using the shared Room EPG
  model.
- Added TV-source selection in Settings with a process restart to rebuild the
  selected provider graph.
- Added provider-aware login, account controls, diagnostics, and playback
  behavior.
- Added parser, cache-policy, provider-selection, channel-ID, and seed-list
  tests.

## Privacy and compatibility

- Preserved application ID `dev.madusha.sltv` and Free TV branding.
- Kept provider-specific tokens and caches isolated from the Dialog account
  session.
- Excluded local identifiers, probe material, private specifications, and
  archive-era sandbox notes from the public tree.
