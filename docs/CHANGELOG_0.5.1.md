# 0.5.1 — three engines

Engines: **Free** (PEO guest, no sign-in; the old "PEO TV Free"), **PEO TV** (your own PEO account, new), **Dialog Play** (unchanged).

PEO TV engine
- Same PEO catalogue/guide/stream code as Free; only the session differs (`PeoSession` account mode): the account's own tokens, refreshed via `auth/v2/token`. A refused refresh (4xx other than 429) clears the session and returns to the PEO sign-in; network/5xx failures keep it. No silent fall-back to a guest.
- `PeoAccountStore`: tokens (+ phone, profile name) AES-GCM encrypted via the Keystore, password never stored. Device id = random UUID generated once per install and reused.
- Account calls present as the web client: `platform: "WEB"`, Firefox user agent (the shared client's UA interceptor is swapped for this engine so the header is really sent).
- `PeoAuthApi`: number check (`auth/validate`), password login, sign-up (`new-otp` → `verify-otp` → `signup` → profile), password reset (`forgot-password` → `verify-reset-password-otp` → `reset-password`), `me/profiles` read/create.
- Sign-in screen (`PeoLoginScreen`): phone → password, or phone → OTP → name+password → profile; "Forgot password?" flow; "Use the Free engine / Dialog Play instead".
- Lockout safety: every call is made once per button press, no retries. Failed sign-ins add a client cooldown (3 s, 60 s after 3 failures, 5 min after 423/429). Passwords/codes are never logged; Diagnostics shows `peo-auth <step>` rows with status and timing only.

Sources & accounts
- Three cards (Free, PEO TV, Dialog Play); PEO card shows sign-in state (masked number) and Sign out.

Other
- Fresh installs still default to Free. Version 0.5.1 (code 15).

Unverified (no way to test from the build sandbox)
- Response shapes of login/signup are assumed to carry the same `tokens` object as the guest call; if not, the sign-in says so and Diagnostics shows the status codes.
- Whether the web device id/UA combination is accepted from this app is untested.
- Whether a profile is required before the catalogue works is untested ("Continue without a profile" exists for that case).
