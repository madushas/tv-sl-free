# 0.7.0 – TV SL Free: Google TV completeness, accessibility and hardening

The app is renamed **TV SL Free** (was "Free TV"). The application id, deep-link
scheme and Keystore aliases are unchanged, so upgrades keep their data and sign-in.

## New
- **Search:** channels by name or number and programmes by title, with the same play/catch-up rules as the Guide.
- **Subtitle tracks:** a CC menu in the player (Off, or any text track the stream provides) and a CC badge while captions are on.
- **HDMI audio passthrough:** opt-in AC3/E-AC3/DTS bitstream to an AV receiver; PCM otherwise.
- **Picture-in-picture:** Home while watching leaves the video in a PiP window with the video's aspect ratio.
- **Live tab input:** the lineup and guide are published to the system TV input so channels appear in the Android TV Live tab; sessions play in-app and respect parental channel locks.
- **Launcher preview row:** a TV SL Free channel with what's on, kept in step with the lineup.
- **Programme reminders:** hold OK on a Guide programme to set one; delivered in-app and by an inexact alarm (survives reboot), with a tappable notification and a Settings list to cancel.
- **Media keys and Assistant:** the MediaSession publishes channel/programme metadata and maps play/pause/next/previous without touching D-pad keys.
- **Sinhala and Tamil UI** in addition to English, with every UI string extracted to resources.
- **Watch Next opt-out:** Settings now clears and stops the launcher's continue-watching row.
- **"Forget this device":** generates a fresh device id and masks the id on screen by default.

## Changed
- **Focus memory:** each tab remembers its focused item and scroll position across the player and sub-screens; the rail hands focus back to the current tab.
- **10-foot readability:** the smallest type styles are larger and the system "remove animations" setting is honoured.
- **Honest states:** empty, loading and error states now each say what they are and offer the next action; one toast implementation replaces four.
- **TalkBack:** selected states, tab roles, headings and progress values are exposed; toasts are live regions.
- **Guide layout:** a focused programme block can no longer hide behind the sticky channel column.
- **MENU-less remotes:** hold OK on a channel card opens its options (hide, move, PIN lock, favourite).

## Security
- The device uid is embedded in **debug builds only**; release builds always compile an empty default.
- Signing out of PEO, a refused session, or switching providers now wipes cached API responses and guide rows like the Dialog sign-out already did.
- Cloud backup and device-to-device transfer are excluded for all app data.
- The Gradle distribution and every dependency are checksum-verified.

## Performance
- Guide windows are mapped off the main thread; one shared airing-now flow replaces two, backed by a new EPG index (Room v8).
- Neighbour prefetch is cancelled on every zap; the 500 ms progress ticker stops while the banner is hidden; the player collects EPG flows only inside the panels that show them.
- The last screen is drawn from a non-sensitive hint while the session decrypts in the background.

## Fix
- `ChannelOrderTest.numbersAreNotChanged` asserted the wrong thing (failing since 0.6.3).

## Tests
- Unit tests only; 7 new test classes. This release was not run on a TV. Device checks still needed: PiP on TV, passthrough with a real receiver, Live tab listing/EPG/playback, launcher rows, reminder notifications, long-press, Assistant commands, and 3 m readability.

## Files
- See the commit history between `0.6.4` and this release; about 90 files changed across `app/src/main`, plus `app/build.gradle.kts` (0.7.0, code 25), README, NOTICE, FEATURES, SCOPE.
