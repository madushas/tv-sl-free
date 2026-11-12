# 0.5.4 — Dialog Play sign-in (OTP) and a new sign-in screen

Implements AUTH_FLOWS §1.7 (verified live on 2026-11-07 against a real account; not yet exercised from this app).

- **Sign in with a number**: Dialog mobile/broadband number -> SMS code -> signed in.
  1. `POST api/client/v1/global/send_otp?accessKey=…` (no bearer): `{subscriber_uid, purpose:"LOGIN", device_type:"SMART_TV", type:"NUMERIC"}`. The number is sent in local 9-digit form (0 / 94 prefixes are stripped). The server may text a different number than the one entered (the account's registered contact) — the screen shows the masked target it reports.
  2. `POST api/client/v2/global/login` `{login_type:"OTP_LOGIN", username, otp_code, device, device_class:"STB", device_type:"SMART_TV", device_os:"ANDROID"}` — links this device to the account (short-lived token, discarded).
  3. Ordinary Mac sign-in on the now-linked uid for the real 12 h session.
- **Device class is remembered** (`TokenStore.deviceClass`): a device linked by OTP signs in again as `STB`/`SMART_TV`; a uid typed in by hand (or any existing install) stays `TV`/`Android TV`. Existing installs are unaffected.
- **Rate-limit safety**: each call happens once per button press; wrong codes add a client cooldown (3 s, 60 s after three failures, 5 min after a "too many" answer); "Send a new code" has a 30 s minimum gap. The code is never stored or logged.
- **New sign-in screen** (same two-pane look as PEO TV sign-in): number -> code; secondary options: device ID (advanced, kept), Free engine, PEO TV. Username/password is removed from the UI (no working password path was ever observed).
- Version 0.5.4 (code 18).

Notes
- The OTP link registers a new device on the account (it appears in Sources → Dialog → Registered devices and in the official app's device list, as a SMART_TV).
- If the code step answers 400/401/403, Diagnostics (`otp-login`, `login`) shows the status codes; no automatic retries.
