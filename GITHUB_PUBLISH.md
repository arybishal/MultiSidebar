# GitHub publish — remaining steps (browser + user approval)

Status 2026-12-20: v1.1.0 built/signed/verified, keystore backed up
to private `arybishal/App-Keystores` under `MultiSidebar/`. The
GitHub connector cannot finish publishing: `create_repository`
returned `403 Resource not accessible by integration`, and the MCP
catalogue has no create-release / upload-asset / set-topics tool.
The parent agent must do these via the live browser (same route as
ArrowManga/DigiRoom), then the source push can go through the
connector.

## 1. Create the public repo (browser, signed in as arybishal)

- https://github.com/new — name `MultiSidebar`, **Public**,
  no README/.gitignore/license initialization (empty repo).
- Description: `Multi Sidebar — Android sidebar switcher for your own accounts: tap a name to switch accounts, each signed in separately on the official muse.ai pages, with in-app GitHub updates.`
- Topics: `android`, `kotlin`, `multi-account`, `sidebar`,
  `account-switcher`, `webview`

## 2. Add repo to Muse GitHub App selection (user approval)

Like ArrowManga: user approves adding `arybishal/MultiSidebar` to
the Muse GitHub App repository selection (GitHub Mobile prompt).
Without this the connector cannot push source.

## 3. Push source (connector snapshot, after step 2)

Source dir `~/workspace/multi-account-agent-app`, branch `main`,
message `Multi Sidebar v1.1.0 — sidebar account switcher with in-app GitHub updates`.
Push these 29 UTF-8 files (secret-scanned 2026-12-20; `keystore/`,
`*.apk`, `local.properties`, build dirs excluded by `.gitignore`):

`.gitignore`, `FIRST_TEST_CHECKLIST.md`, `GITHUB_PUBLISH.md`,
`PLAN.md`, `README.md`, `RELEASE_NOTES_v1.1.0.md`, `RESEARCH.md`,
`UPDATE_GUIDE.md`, `app/build.gradle.kts`,
`app/src/main/AndroidManifest.xml`,
`app/src/main/java/com/arybishal/multisidebar/{App,AppLock,MainActivity,ProfileActivity,Sidebar,Store,Updater}.kt`,
`app/src/main/res/drawable/ic_launcher_{background,foreground}.xml`,
`app/src/main/res/mipmap-anydpi-v26/ic_launcher{,_round}.xml`,
`app/src/main/res/values/styles.xml`,
`app/src/main/res/xml/file_paths.xml`, `build.gradle.kts`,
`gradle.properties`, `gradle/wrapper/gradle-wrapper.properties`,
`gradlew`, `gradlew.bat`, `settings.gradle.kts`

Not pushed: `gradle/wrapper/gradle-wrapper.jar` (binary; the
connector snapshot is UTF-8 only — cloners use a local Gradle 8.9,
as README states). Read the repo back after pushing and scan it
for secrets before calling it done.

## 4. Publish release v1.1.0 (browser)

- https://github.com/arybishal/MultiSidebar/releases/new
- Tag `v1.1.0` (new, target `main`), title `Multi Sidebar v1.1.0`,
  Latest release (not draft/pre-release).
- Notes: contents of `RELEASE_NOTES_v1.1.0.md`.
- Attach `~/workspace/multi-account-agent-app/MultiSidebar-v1.1.0.apk`
  (5.1 MB, versionCode 2, SHA-256
  `a1336c6a9ca168e16567443ac05f36be48a7bb112c3bddf18a43e1f1515a5612`).
- Read the release page back: Latest label + APK asset attached.
  The app's updater reads exactly this release, so this also
  proves the update endpoint the installed app will poll.

## Publish attempt 2026-12-23 (v2.1.0) — BLOCKED on repo selection

User said "Publish it / Do everything". Verified: repo
`arybishal/MultiSidebar` exists, public, still EMPTY (commits API
409). Secret scan clean: 35 UTF-8 source files ready to push
(keystore/, *.apk, local.properties, gradle-wrapper.jar excluded;
build.gradle.kts only references keystore property names, no values).
Updater expects: tag `v2.1.0`, any `.apk` asset (use
`MultiSidebar-v2.1.0.apk`, 5,412,999 bytes), notes = numbered list
from RELEASE_NOTES_v2.1.0.md, not draft/pre-release.

Push attempt via connector snapshot failed:
`403 Resource not accessible by integration` on initializing
README.md — the repo is NOT selected in the Muse GitHub App
installation yet. Repo rechecked after: still empty, nothing pushed,
no sync record advanced.

Remaining exact steps:
1. User: open https://github.com/apps/meta-muse-ai/installations/new
   (or GitHub Settings → Applications → Muse → Configure), select
   repository `arybishal/MultiSidebar`, Save. Confirm sudo if asked.
2. Then push the 35-file snapshot to `main` (manifest regenerated
   from .gitignore rules above), read repo back, secret-scan it.
3. Create release via browser (MCP has no create-release/upload):
   tag `v2.1.0`, title `Multi Sidebar v2.1.0`, notes from
   RELEASE_NOTES_v2.1.0.md, attach `MultiSidebar-v2.1.0.apk`,
   Latest, publish.
4. Verify https://api.github.com/repos/arybishal/MultiSidebar/releases/latest
   returns v2.1.0 + APK asset. Only then updater works.
