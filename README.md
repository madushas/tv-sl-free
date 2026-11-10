# Free TV

Free TV is a clean-room, remote-first Android TV client designed to support
multiple live-TV engines behind one TV-native experience. The current build
ships the **Dialog Play / UniqTV engine**; additional engines are being designed
behind the same provider abstraction.

The app focuses on live playback, guide data, fast channel switching, and
reliable use with a D-pad or TV remote. It does not bypass subscriptions,
entitlements, DRM, or app-integrity protections.

## Current status

- **Version:** `0.3.2` (`versionCode 5`)
- **Current engine:** Dialog Play / UniqTV
- **Platforms:** Android TV 7+ (`universal`) and Android TV 12+ (`modern`)
- **Playback:** Media3 ExoPlayer with DASH/Widevine for the current engine
- **Data:** Room cache, encrypted token storage, local favourites, EPG search,
  diagnostics, parental PIN controls, and provider-ready boundaries

Feature-level status is tracked in [`FEATURES.md`](FEATURES.md). Detailed
engine implementation notes and live-service verification records are kept
locally under the ignored `.local/docs/` directory and are not part of the
public repository.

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
| `app/src/main` | Shared Android TV application and current engine |
| `app/src/modern`, `app/src/universal` | Device-tier differences |
| `docs/CHANGELOG_0.3.md` | Version 0.3 changes |
| `SCOPE.md` | Security, licensing, and product boundaries |
| `FEATURES.md` | Feature tracker and next priorities |

## Scope and privacy

Each engine must use the user's own legitimate access and must respect the
entitlements returned by its backend. VOD/catch-up, paywall bypass, DRM
circumvention, modified official applications, and telemetry are outside the
project's scope unless explicitly documented for a future engine.

Do not commit tokens, device identifiers, raw traffic captures, or local probe
material. Development-only probes and verification notes belong under the
gitignored `.local/` directory.

## Contributor guidance

Keep engine-specific authentication, networking, and response mapping behind
provider boundaries so new engines do not leak into shared UI or domain code.
Never override backend entitlement flags or commit tokens, device IDs, raw
captures, or decompiled material. If API behaviour needs confirming, use only
your own account and device, redact secrets and signed URL parameters, and
share response shapes rather than live values.

## License

See [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE).
