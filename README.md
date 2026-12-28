# TV SL Free

TV SL Free is an independent, remote-first Android TV client for Sri Lankan
live TV. It supports several live-TV engines behind one TV-native experience.

It focuses on live playback, guide data, fast channel switching and reliable
use with a D-pad. It does not bypass subscriptions, entitlements, DRM or
app-integrity protections.

![TV SL Free Live TV screen: top tabs, featured programme and channel row](docs/screenshots/live.png)

*The Free engine on Android TV: top tabs, the featured programme and the channel row.*

| Guide timeline | Settings and colour themes |
| --- | --- |
| ![TV SL Free Guide timeline](docs/screenshots/guide.png) | ![TV SL Free Settings with colour theme setting](docs/screenshots/settings.png) |

> **Not affiliated with Dialog Axiata PLC, PEO TV or Google LLC.** "Dialog",
> "PEO TV", "Android TV" and "Google TV" are trademarks of their respective owners and are
> used here only to describe which services the app can talk to.

## Current status

- **Version:** `0.10.0` (`versionCode 29`)
- **Engines** (chosen under *Sources*; switching restarts the app):
  - **Free**: anonymous PEO guest, no account.
  - **PEO TV**: your own PEO account, including catch-up for programmes your account can replay.
  - **Dialog Play**: your own Dialog account (SMS code or device-ID sign-in).
    **This engine only works on a Dialog internet connection** (SIM broadband
    or hotspot) - its video CDN is not reachable from other networks. The two
    PEO engines work on any connection.
- **Platforms:** Android TV 7+ (`universal`) and Android TV 12+ (`modern`)
- **Playback:** Media3 ExoPlayer, DASH/Widevine or clear HLS depending on engine
- **UI:** Google TV-style top tab bar (Live TV, Guide, Search, Settings), a
  featured programme hero with channel rows on Live, a timeline Guide, and
  Settings with five colour themes, sources & accounts, reminders and hidden
  channels — with English, Sinhala and Tamil strings
- **Google TV extras:** a TV input for the Live tab and system guide, launcher
  preview row, Watch Next, picture-in-picture, media-key controls, programme
  reminders, HDMI audio passthrough and subtitle track selection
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
