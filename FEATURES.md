# TV SL Free — Feature Tracker

**Project:** `TV SL Free` — A fast, FOSS Android TV client with a multi-engine architecture.
**Engines (0.6.3):** Free (anonymous PEO guest), PEO TV (own account, with catch-up), Dialog Play (own account; SMS-code sign-in verified on device, device-ID for an already-paired box). Chosen under Sources; switching restarts the app.
**Note:** most rows below date from the Dialog-only era; the list is a roadmap, not a verified status.
**Target:** Android TV and Google TV devices (Android 7+ `universal`, Android 12+ `modern`). Widevine L1 is needed for DRM content; devices without it play only clear streams.
**Architecture:** Kotlin + Compose for TV + Media3 ExoPlayer + Room + OkHttp + kotlinx.serialization + DataStore.
**Auth:** per engine. Dialog: SMS-code sign-in (or device-ID for an already-paired box). PEO TV: own account, password login. Free: anonymous guest token.

---

## Legend

| Badge | Meaning |
|-------|---------|
| ✅ **Done** | Implemented. The row notes say what was verified and on which device |
| 🟡 **Partial** | Core works, needs polish/UI |
| 🔄 **In Progress** | Actively being coded |
| ⏳ **Planned** | Spec'd, not started |
| ❌ **Won't Do** | Explicitly excluded (FOSS, scope, or philosophy) |

---

## 1. Authentication & Account

| Feature | Status | Notes |
|---------|--------|-------|
| Mac Login (device UID) | ✅ Done | Silent on registered boxes; 401 if UID unknown |
| Device ID Override (Settings) | ✅ Done | "Enter device ID of a paired TV" field |
| Auto-Re-login on 401 | ✅ Done | `SessionManager` intercepts 401 → Mac re-login → retry |
| Token Encryption (Keystore AES-GCM) | ✅ Done | `TokenStore` encrypts access/refresh tokens |
| Refresh Token Flow | ✅ Done | `POST /api/client/v2/global/refresh` (v2 endpoint verified) |
| Profile Switcher | ⏳ Planned | `GET /users/{uid}/profiles` → switch `profile_id` for lineup |
| Multi-Account Quick Switch | ⏳ Planned | Multiple Dialog accounts in one household |

---

## 2. Channel Lineup & Discovery

| Feature | Status | Notes |
|---------|--------|-------|
| Full Lineup Load (packages → v2/channels → entitlements) | ✅ Done | 49 entitled channels, correct position order |
| Channel Logos (`/global/images/{id}?accessKey=...&w&h`) | ✅ Done | VERIFIED: accessKey credential, Bearer optional; self-heals stale cached URLs |
| Channel Categories/Groups | ⏳ Planned | From `categories/channels` (optional UI grouping) |
| Favorites (⭐ toggle, filter tab) | 🟡 Partial | `FavoritesRepository` + `LiveViewModel` exist; need long-press UI on `ChannelCard` |
| Channel Reorder | ✅ Done | Move up/down from a card's options (full lineup only). Saved locally (`channel_order`, Room v6), applies to Live, zap and the player panel. Reset in Settings |
| Hide Unwanted Channels | ⏳ Planned | Local `hidden_channels` table; filter from lineup |
| Channel Search (by name/number) | ✅ Done | Search tab finds channels by name or number and programmes by title with live/catch-up actions. Number entry (0-9) → direct tune |

---

## 3. EPG / Guide

| Feature | Status | Notes |
|---------|--------|-------|
| Now/Next on Channel Cards | ✅ Done | `EpgRepository.airingNow()` → `LiveViewModel` |
| Full Guide Screen (grid) | ✅ Done | `GuideScreen` with LazyVerticalGrid, 3-hour blocks |
| Programme Detail (description, age rating) | ✅ Done | Expanded banner in player |
| EPG Search (3-day window) | ❌ Removed | Dropped in 0.5.3 with the Search tab |
| Catchup Indicator on Cards | ⏳ Planned | `timeshiftable` + `ts_rec_duration` → show 🔄 badge |
| Parental Rating Display | 🟡 Partial | `min_age` from EPG; need PIN gate on tune |

---

## 4. Live Playback (Media3 ExoPlayer)

| Feature | Status | Notes |
|---------|--------|-------|
| DASH + Widevine L1 | ✅ Done | **VERIFIED LIVE on a real Android TV box over a Dialog connection (2026-11-04)**: manifest + L1 licence + H.264 HW decode + audio |
| Per-Channel DRM Config | ✅ Done | `MediaItem.DrmConfiguration` per tune (fixed license-URL reuse bug); licence session verified (`GenerateKeyRequest`, streaming) |
| Instant Zap (debounced + prefetch) | ✅ Done | 150ms debounce; neighbour prefetch on ready |
| Live Buffer Progress Bar | ✅ Done | Gray=ahead (seekable), Color=played, Live-edge marker |
| Playback Speed Control | ✅ Done | 0.5x → 1x → 1.5x → 2x → 4x cycle |
| Rewind (to programme start/previous) | ✅ Done | `seekTo(programmeStartMs)` via EPG |
| Fast Forward (+30s) | ✅ Done | Clamped to live edge |
| Buffer/Stall Watchdog | ✅ Done | VERIFIED on TV: 20s silent stall → honest error + Retry (ExoPlayer retries recoverable errors forever otherwise) |
| Expired Link Auto-Refresh | ✅ Done | 401/behind-live-window → fresh `live/channels/{uid}` call |
| Audio Track Selection | 🟡 Partial | `onAudioOptions` wired; need MenuPanel UI |
| Subtitle Track Selection | ⏳ Planned | Same as audio; Media3 supports `TRACK_TYPE_TEXT` |
| Quality Selector (Auto/1080p/720p/480p) | ✅ Done | `StreamQuality` enum; `trackSelectionParameters` |


---

## 5. Player UI / Overlay (ModernPlayerBanner)

| Feature | Status | Notes |
|---------|--------|-------|
| Channel Logo + Number + Name | ✅ Done | `AsyncImage` with authenticated logo URL |
| Now Playing Title + Time | ✅ Done | `clock(startMs)–clock(endMs)  title` |
| Progress Bar with Buffer | ✅ Done | Live: gray ahead; VOD: full duration |
| Live Badge + Current Clock | ✅ Done | "14:32 LIVE" on live streams |
| Rewind / Fast-Forward Buttons | ✅ Done | `FastRewind` / `FastForward` icons on live |
| Expanded Description | ✅ Done | OK toggles: compact → expanded → hidden |
| Next Programme Preview | ✅ Done | "Next: 15:00  Show Title" |
| Playback Speed Badge | ✅ Done | "1.5x" chip in top-right |
| Quality Badge | ✅ Done | "Auto / 1080p / 720p" chip |

---

## 6. Navigation & Input

| Feature | Status | Notes |
|---------|--------|-------|
| D-Pad Zap (Up/Down) | ✅ Done | `KEYCODE_CHANNEL_UP/DOWN` + `DPAD_UP/DOWN` |
| Last Channel Toggle | ✅ Done | `KEYCODE_LAST_CHANNEL` |
| Number Entry (0-9) | ✅ Done | 4-digit buffer → auto-tune |
| Guide Key (`KEYCODE_GUIDE`) | ✅ Done | Opens GuideScreen |
| Info Key (`KEYCODE_INFO`) | ✅ Done | Toggles expanded banner |
| Menu/Settings Key | ✅ Done | Opens MenuPanel (Quality/Audio) |
| Back Handling | ✅ Done | Panel → Expanded → Overlay → Exit |
| Remote-Friendly Focus | ✅ Done | `focusRestorer`, proper focus order |

---

## 7. Settings & Preferences

| Feature | Status | Notes |
|---------|--------|-------|
| Stream Quality (Auto/1080p/720p/480p) | ✅ Done | Persisted in DataStore |
| Resume Last Channel on Launch | ✅ Done | Toggle in Settings |
| Device ID Display | ✅ Done | Shows current UID; edit field for override |
| Diagnostics Screen | ✅ Done | Last 50 API calls + failures |
| Clear Guide Cache | ✅ Done | Button in Settings |
| Sign Out | ✅ Done | Clears tokens + DB + last channel |

---

## 8. Theming & Branding (Dedicated — Not Dialog's)

| Feature | Status | Notes |
|---------|--------|-------|
| Custom Color Palette | ⏳ Planned | Teal/Slate primary; dark-mode first; no Dialog red |
| Typography Scale | ⏳ Planned | Inter / IBM Plex Sans; TV-safe sizes |
| Icon Set | ⏳ Planned | Material Symbols (rounded) + custom channel icons |
| Splash / Boot Animation | ⏳ Planned | Subtle, <1s; respects `prefers-reduced-motion` |
| Accent Color per Section | ⏳ Planned | Live=Teal, Guide=Amber, Settings=Slate |

---

## 9. Platform Integration (Android TV)

| Feature | Status | Notes |
|---------|--------|-------|
| Leanback Launcher Icon/Banner | ✅ Done | `android:banner` + `android:icon` |
| MediaSession + MediaController | ⏳ Planned | "Hey Google, play Channel One" |
| Recommendations Row (TV Home) | ⏳ Planned | `ContentRecommendations` for "Live now" |
| Picture-in-Picture | ❌ Won't Do | Excluded per scope |
| Cast Receiver | ❌ Won't Do | Excluded per scope |
| Voice Search (Assistant) | ⏳ Planned | `SearchManager` + `VoiceInteractor` |
| Boot Receiver → Auto-Resume | ⏳ Planned | `BOOT_COMPLETED` → launch + tune last |

---

## 10. Reliability / Offline / FOSS

| Feature | Status | Notes |
|---------|--------|-------|
| DNS Fallback (pinned IPs + DoH) | ✅ Done | Pinned API IPs + DNS-over-HTTPS (1.1.1.1/8.8.8.8) for ALL hosts incl. CDN — survived a live router-DNS outage |
| Host Failover (api1 ↔ api3) | ✅ Done | `HostFailoverInterceptor` |
| Encrypted Token Storage | ✅ Done | Keystore AES-GCM; survives uninstall |
| Room DB (Channels, EPG, Favorites) | ✅ Done | WAL mode; 49 ch + 3-day EPG fits <2 MB |
| No Analytics / Tracking | ✅ Done | Zero telemetry; FOSS |
| No Crashlytics / Play Vitals | ❌ Won't Do | Excluded per scope |
| Structured Logs (local only) | ✅ Done | `Diagnostics` ring buffer; user can export |
| Automatic Log Upload | ❌ Won't Do | Excluded per scope |
| ProGuard / R8 Optimized | ✅ Done | `minifyEnabled true` |

---

## 11. Advanced / Power User (Later)

| Feature | Status | Notes |
|---------|--------|-------|
| Local DVR (record to storage) | ⏳ Planned | Download DASH segments + encrypt; needs foreground service |
| Offline "Download for Later" (non-DRM) | ⏳ Planned | Free-to-air only; DRM prevents offline |
| Multi-Device Sync (favorites/order) | ⏳ Planned | Optional encrypted sync via user's own WebDAV |
| Channel Logo High-Res (POSTER/SHADOW) | ⏳ Planned | For Guide detail view |
| EPG "Search All Programmes" (3-day) | ⏳ Dropped for now | Search tab removed in 0.5.3 |
| Sleep Timer (30/60/90 min) | ⏳ Planned | Common TV feature |
| Quick Settings Tile (Android TV 14+) | ⏳ Planned | Toggle test mode / quality |

---

## Build & Release

| Item | Status |
|------|--------|
| Gradle 8.14 + AGP 8.11 + Kotlin 2.1 | ✅ |
| KSP (Room) + Kotlinx Serialization | ✅ |
| Modern / Universal Flavors (DeviceTier) | ✅ |
| `assembleModernDebug` → `app-modern-debug.apk` | ✅ |
| Version Code/Name from `gradle.properties` | ✅ |
| Signing Config (debug + release) | 🟡 Partial (debug works) |

---

## API Endpoints Used (Verified Live)

| Endpoint | Purpose | Auth |
|----------|---------|------|
| `POST /api/client/v2/global/login` | Mac login → Bearer tokens | Body: `device` UID |
| `POST /api/client/v2/global/refresh` | Refresh access token | Bearer refresh |
| `GET /api/client/v1/default/users/{uid}/packages?device_class=TV` | Entitled package IDs | Bearer |
| `GET /api/client/v2/default/channels?packages=...&translation=en` | Channel metadata + logos | Bearer |
| `GET /api/client/v2/default/users/{uid}/channels?packages=...&profile_id=...` | Entitlements per channel | Bearer |
| `GET /api/client/v1/default/users/{uid}/live/channels` | **Batch** stream links (49 ch) | Bearer |
| `GET /api/client/v2/default/shows/grid?start_date&end_date&channels=...` | EPG grid (3-day) | Bearer |
| `GET /api/client/v1/global/images/{id}` | Channel logos | Bearer |
| `GET /api.client/v1/default/users/{uid}/profiles` | Profile list | Bearer |
| `GET /api.viu.lk/drmproxy/bp/wv/license?lat=...&jwt=...` | Widevine license | JWT in query |

---

## Excluded (Explicit)

| Feature | Reason |
|---------|--------|
| Picture-in-Picture | Scope; adds complexity for marginal gain |
| Cast Receiver | FOSS; no Google Cast SDK dependency |
| Crashlytics / Firebase Analytics | FOSS; zero tracking |
| Dialog Branding/Colors | Dedicated theme; not a Dialog product |
| Paid/VOD/TV Store | Free channels only |
| DVB/Scan/Offline DRM | Out of scope |

---

## Next Sprint Priorities (Ordered)

1. **Audio/Subtitle Selector UI** — MenuPanel radio buttons (backend ready)
2. **Parental PIN** — `min_age` gate + encrypted PIN store
3. **Favorites ⭐** — Long-press `ChannelCard` + Favorites tab filter
4. **Channel Reorder/Hide** — Drag-handle in Settings + local tables
5. **Profile Switcher** — Settings → profile list → reload lineup
6. **3-Day EPG Search** — `shows/grid` across 3 days + full-text
7. **Dedicated Theme** — Teal/Slate palette, Inter font, Material Symbols
8. **MediaSession + Recommendations Row** — Platform integration
9. **Sleep Timer + Boot Auto-Resume** — Quality of life
10. **Voice Assistant** — "Play Channel One"

---

*Generated from live implementation state on 2026-11-02. Update after each sprint.*
## 0.6.4 additions

| Feature | Status | Notes |
| --- | --- | --- |
| Hide unwanted channels | ✅ Done | Hold OK (or MENU) on a Live card → Hide this channel; restore in Settings → Hidden channels |
| Channel flip strip | ✅ Done | Up/Down shows two channels either side with their now-titles for about 4 s |
| Sleep until this programme ends | ✅ Done | Sleep cycle: Off → 30 → 60 → 90 → until show ends |
| Stream health warning | ✅ Done | Failed live-playback attempts are counted per channel (local only). Three or more shows a warning icon on the card. Cleared in Settings |
