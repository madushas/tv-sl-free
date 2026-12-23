# Scope

This project is an independent, multi-engine Android TV client. It has three
engines: Free (PEO anonymous guest), PEO TV (the user's own PEO account) and
Dialog Play (the user's own Dialog account, via the UniqTV API). Each engine
is built against the API behaviour observed from the maintainer's own use.
Future engines must follow the same boundaries. The project does not include,
embed, or depend on:

- Any modified/patched/re-signed build of Dialog's own apps
- Any bypass of PairIP, root detection, or other app-integrity checks
- Catch-up or VOD the user's account is not entitled to. Replay is played only
  where the user's own account's backend returns a replay URL for a past
  programme. The app does not create, unlock or guess replay access.
- Any code that alters or overrides the `purchased` / entitlement flags a
  user's account receives from the backend

The app shows a user exactly the channels and programmes their own logged-in
account is entitled to, the same way the official app does, with a lighter and
faster TV-native UI. The Free engine uses only the public guest feed. If a change request, issue, or PR tries to move this project
toward entitlement bypass or DRM circumvention, it's out of scope — please
don't submit those.

No credentials, tokens, device identifiers, or network captures belonging to
any real account are committed to this repository (see `.gitignore`).
