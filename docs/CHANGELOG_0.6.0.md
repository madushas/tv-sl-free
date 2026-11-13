# 0.6.0 – Measured baseline profile (build not verified in the sandbox)

- New `:baselineprofile` module (Macrobenchmark + Baseline Profile plugin 1.5.0; AGP 9 supported per its release notes).
- Generator walks cold start, Live grid, player, zap and sidebar tabs by D-pad.
- `:app` consumes it (`saveInSrc`, merged into main). See docs/BASELINE_PROFILE.md.
- The wildcard `baseline-prof.txt` stays until a measured profile is generated and committed.
