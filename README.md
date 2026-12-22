# Sarala TV

Sarala TV is a clean-room, remote-first Android TV client that supports several
live-TV engines behind one TV-native experience.

It focuses on live playback, guide data, fast channel switching and reliable
use with a D-pad. It does not bypass subscriptions, entitlements, DRM or
app-integrity protections.

## Current status

- **Version:** `0.6.4` (`versionCode 24`)
- **Engines** (chosen under *Sources*; switching restarts the app):
  - **Free**: anonymous PEO guest, no account.
  - **PEO TV**: your own PEO account, including catch-up for programmes your account can replay.
  - **Dialog Play**: your own Dialog account (SMS code or device-ID sign-in).
- **Platforms:** Android TV 7+ (`universal`) and Android TV 12+ (`modern`)
- **Playback:** Media3 ExoPlayer, DASH/Widevine or clear HLS depending on engine
- **UI:** Live grid, Guide, Rewind TV (replayable past programmes), Settings, Sources
- **Data:** Room cache, encrypted token storage, local favourites, diagnostics,
  parental PIN controls, provider-isolated networking
- **Performance:** zap-to-first-frame timings, request/cache counters,
  low-tier reduced effects, a baseline-profile module (see `docs/BASELINE_PROFILE.md`)

Engine notes and live-service verification records are kept locally under the
ignored `.local/docs/` directory and are not part of the public repository.
Changes are not claimed as tested unless a changelog says who tested them.

## Build and test

```bash
./gradlew assembleModernDebug assembleUniversalDebug
./gradlew testModernDebugUnitTest
```

Install one flavour at a time:

| Flavour | Android version | Intended use |
| --- | --- | --- |
| `modern` | Android 12+ | Newer TV devices, larger playback buffers |
| `universal` | Android 7+ | Older or lower-powered TV devices |

The application ID is `dev.madusha.sltv`.

## Repository guide

| Path | Purpose |
| --- | --- |
| `app/src/main` | Shared Android TV application and engines |
| `app/src/modern`, `app/src/universal` | Device-tier differences |
| `baselineprofile` | Baseline-profile generator (run on a device) |
| `docs/CHANGELOG_*.md` | Per-version changes |
| `docs/BASELINE_PROFILE.md` | How to generate the baseline profile |
| `SCOPE.md`, `FEATURES.md` | Scope rules and roadmap |

## Scope and privacy

Each engine must use the user's own legitimate access and must respect the
entitlements returned by its backend. Catch-up is offered only where the
user's own account is entitled to it. Paywall bypass, DRM circumvention,
modified official applications, ads, analytics and telemetry are outside the
project's scope. See `SCOPE.md`.

Do not commit tokens, device identifiers, raw traffic captures, keystores or
local probe material. Development-only probes belong under the gitignored
`.local/` directory.

## Contributor guidance

Keep engine-specific authentication, networking and response mapping behind
provider boundaries so engines do not leak into shared UI or domain code.
Never override backend entitlement flags. If API behaviour needs confirming,
use only your own account and device, redact secrets and signed URL
parameters, and share response shapes rather than live values.

## License

See [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE).
