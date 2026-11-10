# Scope

This project is a clean-room, multi-engine Android TV client. The current
engine targets Dialog's free live-TV offering, built against the
UniqTV/`api.viu.lk` API observed in traffic from the maintainer's own account.
Future engines must follow the same boundaries. The project does not include,
embed, or depend on:

- Any modified/patched/re-signed build of Dialog's own apps
- Any bypass of PairIP, root detection, or other app-integrity checks
- VOD or catch-up content (a separate paid add-on, not covered here)
- Any code that alters or overrides the `purchased` / entitlement flags a
  user's account receives from the backend

The app shows a user exactly the channels their own logged-in account is
entitled to, the same way the official app does, with a lighter and faster
TV-native UI. If a change request, issue, or PR tries to move this project
toward entitlement bypass or DRM circumvention, it's out of scope — please
don't submit those.

No credentials, tokens, device identifiers, or network captures belonging to
any real account are committed to this repository (see `.gitignore`).
