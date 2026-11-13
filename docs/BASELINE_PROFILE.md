# Baseline profile

Replaces the hand-written wildcard profile with one measured on a device.

1. Connect the Android TV or Google TV device over ADB and keep it awake on the home screen. Unrooted devices need Android 13 (API 33) or newer; older devices need root.
2. Run: `./gradlew :app:generateModernBaselineProfile` (use `Universal` for the universal flavour).
3. The output lands in `app/src/main/generated/baselineProfiles/`. Commit it.
4. Delete `app/src/main/baseline-prof.txt` (the wildcard) so only the measured profile ships.

Notes
- The task installs a benchmark build with the same applicationId; if its signature differs from your installed app, Android needs the old one uninstalled first. That clears app data (sign-ins), and the run starts on the Free engine.
- It needs network (channel list + playback). Re-run after large UI changes.
- Not verified in the sandbox: no Android SDK here.
