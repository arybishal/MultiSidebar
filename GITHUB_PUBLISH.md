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

## Source pushed 2026-12-23 (v2.1.0)
Repo selection granted and verified. 35-file snapshot pushed to
`main`: commit `9d7691d910f7a38feda275d1dfd83df5b5e1cf4a`
(provider initial commit `1789382098ca8a31b771065f57f3f19ca8bf783b`
underneath; generated README replaced by project README).
Remote tree read back: exactly 35 files, no keystore/APK/jar/
local.properties, secret scan clean. Release creation + APK upload
still via browser (parent); topics not set (no MCP tool).

## Release published 2026-12-23 (v2.1.0) — DONE
Release live: https://github.com/arybishal/MultiSidebar/releases/tag/v2.1.0
— tag v2.1.0 on main (9d7691d), Latest badge, not draft/pre-release,
exact notes from RELEASE_NOTES_v2.1.0.md, asset
MultiSidebar-v2.1.0.apk (5.16 MB) attached. Topics set:
android, kotlin, multi-account, browser. Updater endpoint
releases/latest verified returning v2.1.0 + APK download URL, so
older installs now see the update; v2.2.0 (redesign, pending user
prototype lock) will arrive the same way once released.

## Source pushed 2026-12-23 (v2.2.0)
37-file UTF-8 snapshot pushed to `main`: commit
`618ee1fcb68dde8611dc991c7a366521ff06e0f5` (on top of v2.1.0
9d7691d). Secret scan clean; no keystore/APK/local.properties/
gradle-wrapper.jar. Binary assets (mascot/launcher PNGs in
res/drawable-nodpi + mipmap-*, design/*.webp icon samples) cannot
go through the connector's UTF-8-only snapshot and are NOT on
GitHub — they are inside the release APK; old
res/drawable/ic_launcher_foreground.xml remains on remote
(snapshot has no deletions). Release v2.2.0 + APK upload via
browser (parent): tag v2.2.0, title Multi Sidebar v2.2.0, notes
from RELEASE_NOTES_v2.2.0.md, attach MultiSidebar-v2.2.0.apk,
Latest. Then verify releases/latest returns v2.2.0.

## v2.2.1 source push (2026-12-23)
- Commit `a2572ea8091a442770c9673b1515374b9ef401f4` on `main` ("Multi Sidebar v2.2.1 — crash fix for v2.2.0 launch"), on top of v2.2.0 `618ee1f`.
- 38 UTF-8 source/doc files (v2.2.0 set + `RELEASE_NOTES_v2.2.1.md`); secret scan clean.
- Verified read-back: head = `a2572ea`, remote `app/build.gradle.kts` versionName 2.2.1, `keystore` path absent on remote.
- Excluded: `keystore/`, all `*.apk`, `local.properties`, `gradle-wrapper.jar`, build outputs, binary icon/mascot PNG/WebP assets (UTF-8 snapshot limit; inside release APK).
- Release creation is the parent browser step: tag `v2.2.1`, notes from `RELEASE_NOTES_v2.2.1.md`, attach `MultiSidebar-v2.2.1.apk`, Latest.

## v2.2.2 source push (2026-12-23)
- Commit `957e7485b8c32a1c35cb65b639d9dee010fb484f` on `main` (on top of v2.2.1 `a2572ea`), 40 UTF-8 source/doc files, secret scan clean (prose mentions only).
- Verified read-back: head = 957e7485, remote `app/build.gradle.kts` versionName 2.2.2, `keystore` path absent on remote.
- Excluded: `keystore/`, `*.apk`, `local.properties`, `gradle-wrapper.jar`, build outputs, binary icon/mascot assets (UTF-8 snapshot limit; inside release APK).
- First v2.2.2 attempt timed out on approval with nothing pushed; retry succeeded. Release creation is parent's browser step.

## v2.2.3 source push (2026-12-23)
- Commit `73e5c55e51523e40eed8b5f2fc7ebc4a5bcb7cde` on `main` (on top of v2.2.2 `957e7485`), 41 UTF-8 source/doc files, secret scan clean.
- Excluded: `keystore/`, `*.apk`, `local.properties`, `gradle-wrapper.jar`, build outputs, binary icon/mascot assets (UTF-8 snapshot limit; inside release APK).
- Release creation is parent's browser step: tag `v2.2.3`, notes from `RELEASE_NOTES_v2.2.3.md`, attach `MultiSidebar-v2.2.3.apk`, Latest.

## v2.2.4 source push (2026-12-23)
- Commit `fbc465ea6f0f754ed5d9f20b50fef9c847277403` on `main` (on top of v2.2.3 `73e5c55e`), 42 UTF-8 source/doc files, secret scan clean.
- Verified read-back: remote `app/build.gradle.kts` versionName 2.2.4 / versionCode 9, `keystore` path absent on remote.
- Excluded: `keystore/`, `*.apk`, `local.properties`, `gradle-wrapper.jar`, build outputs, binary icon/mascot assets (UTF-8 snapshot limit; inside release APK).
- Release creation is parent's browser step: tag `v2.2.4`, notes from `RELEASE_NOTES_v2.2.4.md`, attach `MultiSidebar-v2.2.4.apk`, Latest.

- v2.2.5 source pushed 2026-12-23: commit 61291ad662fa6f764eff2898a040dfc2cacdc00a, 43 UTF-8 files, secret scan clean, keystore absent on remote. Release: parent browser step.

- v2.2.6 source pushed 2026-12-23: commit 3133bb28ba1b37cbf14f9f72396f1077a95862a5, 45 UTF-8 files, secret scan clean, keystore absent on remote. Release: parent browser step.
