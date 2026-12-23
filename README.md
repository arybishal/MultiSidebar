# Multi Sidebar

Multi-account Muse workspace: up to 8 Muse accounts, each tab a
separate browser space running the muse.ai web version with its own
saved login. Home dashboard, top account tab strip, Prompt Library,
quick messages, reminders, focus timer, backup and settings —
lavender/white cards with purple-blue gradient (Option 6 design). Only muse.ai opens inside.

**Download:** [latest release](https://github.com/arybishal/MultiSidebar/releases/latest)
— install `MultiSidebar-v2.2.0.apk` (or newer). After that, updates
come in-app (see below).

## How it works

- Each account runs in its own process with its own isolated WebView
  storage (cookies/sessions never mix). Up to 8 accounts, 6 created
  on first launch.
- Option 6 design: lavender background, white rounded cards,
  purple-blue gradient, mascot avatars, floating bottom nav,
  fullscreen on open. The tab strip makes it plain: every
  tab is a separate browser with a different Muse account, showing
  its avatar, name and separate-login status; the active tab is
  gradient-filled and the + add button stays visible. Tap a tab to
  switch (the session resumes, still logged in), long-press a tab
  to rename / pin / remove. Sidebar drawer too (left-edge swipe
  or ☰). Closing the app never signs you out; reopening returns
  each tab to its last page.
- Muse AI browser bar at the top: back / forward / reload /
  home / lock pill / overview / menu. Overview shows every account browser as
  a card. Menus, tab options, text size, settings and the welcome
  guide are bottom sheets.
- muse.ai-only lock: only muse.ai loads inside the app (official
  Meta/Facebook/Google login pages excepted during sign-in); links
  to other sites ask before opening in your normal browser.
- Site lock pill under the tabs shows the current host; find in
  page, text size, copy/share link in the menu sheet.
- Sign-in happens only on the official muse.ai pages inside each
  account; you log in yourself with email/phone + code. The app never
  sees, stores or sends passwords. No script injection, no scraping,
  no automation, no user-agent spoofing.
- Chats, tabs, new chat, settings and token usage inside an account
  are muse.ai's own screens.
- Clear-one-account-data,
  file/photo upload, microphone/camera permission pass-through,
  downloads, optional app lock (phone PIN/fingerprint).

## In-app updates

Updates are published as GitHub Releases in this public repo
(`arybishal/MultiSidebar`) and the app updates itself:

- **Settings → Check for updates** shows the current version and
  checks manually.
- The app also checks in the background on launch (at most every
  6 hours, each new version announced once).
- When a newer release exists, the app shows the version with the
  release-notes feature list as a numbered list, downloads the APK
  in-app with progress, and opens the Android install prompt.
- Every release keeps the same package name
  (`com.arybishal.multisidebar`) and the same signing key, so updates
  install over the old app — **no uninstall, no data loss, logins
  kept**. Android still asks you to confirm the install, and the
  first time it may ask you to allow installs from Multi Sidebar.

## Safety notes

- This is an unofficial container app with its own name/icon/UI; it
  is not Muse and not made by Meta.
- The top bar always shows the current host (muse.ai /
  auth.muse.ai) — check it before typing any sign-in code.
- "Continue with Google/Facebook" buttons may be blocked inside
  WebViews by Google/Meta policy; use the email/phone + code sign-in.
- Using your own accounts on the official pages with no automation
  keeps risk low, but no one can guarantee zero account risk;
  multiple-account policy depends on how accounts were created/used.
- Push notifications like the official app do not work in a WebView
  shell.

## Build

JDK 17 + Android SDK 35 + Gradle 8.9:

```bash
./gradlew assembleRelease
```

Signing: the release keystore lives in `keystore/` (private,
git-ignored, never in this repo). Without it the build falls back to
the debug key — fine for testing, but only builds signed with the
release key install over the published app. See `UPDATE_GUIDE.md`
for the release process, `RESEARCH.md` for the isolation/login
research and honest limits, and `FIRST_TEST_CHECKLIST.md` for the
first phone test.
