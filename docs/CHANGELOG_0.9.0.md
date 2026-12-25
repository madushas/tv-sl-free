# 0.9.0 – TV SL Free: five colour themes

Settings now has an **Appearance** section with a **Colour theme** row. Pressing
OK cycles through five presets and applies them immediately; the choice is
remembered across restarts.

- **Aubergine** (default) – the 0.8.0 look: deep purple surfaces, gold focus,
  coral Live.
- **Midnight (OLED)** – true black background for OLED panels, teal focus,
  coral Live.
- **Charcoal** – neutral graphite with warm orange focus and red-coral Live.
- **Crimson** – deep maroon-black with a red focus and gold Live marks.
- **Cobalt** – deep navy with a sky-blue focus and amber Live marks.

Every preset defines the same full palette (background, surface variants,
focus/primary, text, muted text, Live, warning, star, error and hairline
border). Presets are dark-only on purpose: a TV is usually watched in a dim
room, and light surfaces brighten the whole room and wash out video.

## Contrast is enforced, not eyeballed
A new unit test (`ThemePaletteTest`) measures every preset and fails the build
if any pair drops below its target: text and icons at **>= 4.5:1** on every
surface, badge text at >= 4.5:1 on Live/warning fills, and hairline borders at
**>= 3:1** on background, surface and surfaceVariant.

## Fixes that came along
- Error messages in sign-in and PIN entry now use the theme's dedicated
  error colour instead of the Live accent, so a red or blue focus can never
  style errors oddly.
- The TV input setup screen also follows the chosen theme.
- Settings' Watch Next opt-out no longer calls `clear()` twice (a duplicate
  line from the earlier refactor).

## Upgrading from 0.8.0
Existing installs keep Aubergine; the theme key is new in DataStore and
defaults to it. No migration, data reset or re-sign-in is needed.

## CI refresh
- Workflow moved to the current major action releases (`checkout@v7`,
  `setup-java@v6`, `setup-android@v4`, `setup-gradle@v6`), with Gradle's
  concurrency cancellation, a 45-minute timeout and `workflow_dispatch`.
- Java 21 (Temurin) instead of 17: Gradle 9.6 / AGP 9.4 run cleanly on the
  current LTS toolchain while the app still compiles to Java 17 bytecode.
- SDK packages corrected to `platforms;android-37.0` and
  `build-tools;37.0.0` — API 37 is published as a minor-versioned platform, so
  the old `platforms;android-37` package could not be installed by CI.
- Added an unsigned release build (`assembleModernRelease` +
  `assembleUniversalRelease`) to the gate so R8 resource shrinking is tested
  in CI as well as debug builds.

## Verification
106 unit tests pass (`ThemePaletteTest` adds 2 covering every preset's
contrast and the cycle order); both flavours assemble and lint clean.
Verified on the Android TV-sized emulator: all five themes apply live from
Settings without losing focus or keyboard input, and Cobalt was checked across
a cold restart plus at full player/banner size on Live. Release APKs are
signed with the maintainer's key.
