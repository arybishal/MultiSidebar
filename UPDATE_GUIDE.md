# Multi Sidebar — update & release guide

Repo: https://github.com/arybishal/MultiSidebar (public — the app
checks its Releases with the public GitHub API, no token in the app).

## How updates reach the phone

1. App checks `GET /repos/arybishal/MultiSidebar/releases/latest`
   in the background on launch (throttled to 6 hours, each version
   announced once) and manually from Settings → Check for updates.
2. If the release tag version is newer than the installed
   `versionName`, the app shows the version + release notes as a
   numbered feature list.
3. "Download & install" downloads the release `.apk` asset in-app
   (progress shown) and opens the Android installer.
4. Same package (`com.arybishal.multisidebar`) + same signing key =
   installs over the old app, no uninstall, accounts/logins kept.
   Android still asks the user to confirm, and once to allow
   installs from Multi Sidebar.

## Publishing a new release

1. Bump `versionCode` (+1) and `versionName` in `app/build.gradle.kts`.
2. Build the signed release APK with the SAME keystore in
   `keystore/` (private, git-ignored — never commit it, never attach
   it to a release):
   `./gradlew assembleRelease`
3. Verify: `apksigner verify --print-certs` on the new APK and
   confirm the certificate SHA-256 matches the previous release.
4. Push source to `arybishal/MultiSidebar` (scan first: no keystore,
   passwords, tokens or credentials anywhere in the tree).
5. Create a GitHub Release tagged `v<versionName>` (e.g. `v1.2.0`),
   marked Latest, with the feature list as release notes (one
   feature per line — the app numbers them) and the signed APK
   attached as `MultiSidebar-v<versionName>.apk`.
6. Read the release page back: tag, Latest label, APK asset present.

## Rules that keep updates working

- Never change the package name or signing key. A new key forces
  every user to uninstall (logins lost).
- Keep the keystore backed up privately (owner's private
  `App-Keystores` repo, `MultiSidebar/` folder). Losing it ends
  in-app updates forever.
- Release notes: plain feature lines, no markdown tables — the app
  strips bullets/headings and numbers each line.
- The APK asset name must end in `.apk`; the app picks the first
  `.apk` asset of the latest non-draft, non-prerelease release.
