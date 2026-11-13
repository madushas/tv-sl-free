# 0.6.1 – Docs cleanup (no code change)

- README: current version, three engines, current screens, repository guide.
- FEATURES.md: current engines, search rows reflect the 0.5.3 removal.
- FEATURES.md: removed the single-device target line; the target is Android TV / Google TV generally. Replaced the Retrofit claim (OkHttp is used). Auth line covers all three engines. "tested on hardware/emulator" replaced; the verification note now names only a real-device record.
- SCOPE.md: updated from the Dialog-only era. It names three engines and allows catch-up only where the user's own account returns a replay URL.
- docs/BASELINE_PROFILE.md: unrooted ADB profiling needs API 33+, otherwise root.
