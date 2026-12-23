# Multi-Account Agent App — Plan (2026-12-20)

## User idea
An Android app like Muse, but multiple Muse accounts can be logged in
inside one app and switched with one tap. The user saw a similar app on
GitHub that its maker made paid.

## Honest screening first
1. **No official Muse-account login API is known.** Muse accounts are
   personal Meta accounts. There is no documented OAuth/API that lets a
   third-party Android app log in a user's Muse account and use their
   agent, memory, and connectors. The Meta Model API (dev.meta.ai) gives
   model access only — not the user's Muse account, agent, or memory.
2. **Exact copy is not publishable.** Copying Muse's name, logo, or UI
   exactly risks trademark/impersonation rejection on Google Play and a
   takedown. Own name, own icon, own UI language.
3. **Unofficial session/token tricks are out.** Extracting session
   cookies/tokens, scraping, or reverse-engineering private APIs risks
   account bans and breaks without warning. The app must never see or
   store the user's password.

## Route A — Multi-account container (closest to the idea)
A profile switcher: each profile is an isolated browser container where
the user logs in themselves on the official muse.ai page. The app never
touches credentials; it only keeps profiles separate.

- Kotlin + Jetpack Compose shell: profile list (name, colour, avatar),
  one-tap switch, add/remove profile, optional PIN/biometric lock.
- Isolated storage per profile: AndroidX WebKit multi-profile WebView
  where the device supports it; fallback is a separate process per
  profile with its own WebView data directory suffix.
- Official login page only (muse.ai). No password fields of our own.
- File upload/download, microphone (voice notes), camera permissions
  passed through to the WebView.
- Known limits: push notifications like the official app will not work;
  some login flows block embedded WebViews — this is the make-or-break
  test.
- **Phase 0 test (before building anything big):** a throwaway prototype
  with 2 profiles; verify both can log in on muse.ai, stay logged in,
  and switch without mixing sessions. If login is blocked in WebView,
  Route A stops and Route B is the way.

## UI the user saw and wants (described 2026-12-20)
- A sidebar/drawer slides in from the side over the chat.
- The sidebar lists accounts by name, one row per account
  (e.g. "Mr. Pattern", then the user's other account name).
- Tapping a name opens that Muse account; opening the sidebar again
  and tapping another name switches to that account. Each account
  stays logged in and resumes where it was left.
- Our version of that UI: hamburger/edge-swipe opens the drawer,
  account rows with avatar circle + name + active dot, "+ Add account"
  at the bottom, long-press a row to rename / recolour / remove
  (removing clears only that profile's storage), drag to reorder.
- Memory care: keep the active WebView alive, save state for the rest;
  session cookies persist per profile so switching back needs no
  re-login.

## Route B — Own AI agent app (fully ours, publishable)
Same feeling, own product: multiple agents/personas in one app, each
with its own memory and settings, powered by the user's own API keys
(BYOK — OpenAI/Gemini/Claude/OpenRouter/Groq, like DigitalRoom).

- Multi-agent profiles, chat history per agent, model picker per agent.
- No trademark risk, no account-ban risk, can be published and monetised.
- Does not access the user's real Muse accounts — that is the trade-off.

## Next step
User to share the GitHub link of the paid app they saw, so its licence
and approach can be checked (learn from it, do not copy it). Then pick
Route A Phase 0 test or Route B plan.

## Build status — v1.0.0 launch build (2026-12-20, user approved)
- Route A built as **Multi Sidebar** (`com.arybishal.multisidebar`,
  versionName 1.0.0, versionCode 1, minSdk 28, targetSdk 35).
- Isolation: one process per account (`:profile1`–`:profile12`) +
  `WebView.setDataDirectorySuffix` with generation bump on re-add.
  Research and honest limits: `RESEARCH.md`.
- UI: clean white + green (#506930), sidebar with avatar/name/sub-label/
  active check, add/rename/recolour/remove, app settings + app lock,
  safety note, slim top bar (sidebar, name+host, reload, menu with
  Home / Usage & subscription / Clear this account's data).
- In-account tabs/chats/new chat/usage/settings are muse.ai's own
  screens inside each profile; only verified quick-links used.
- Signed release APK: `MultiSidebar-v1.0.0.apk` (5.1 MB), dedicated
  keystore in `keystore/` (private, git-ignored). apksigner verified
  (v2 scheme). Not published to GitHub/Play.
- Untested: real-device login (no emulator/device here; no account was
  logged into). First-test steps: `FIRST_TEST_CHECKLIST.md`.

## Update system + GitHub — v1.1.0 (2026-12-20, user chose public repo)
- In-app updater added (`Updater.kt`), same pattern as
  DigitalRoom/ArrowManga: Settings shows current version + Check for
  updates; background check on launch (6-hour throttle, each version
  announced once); public GitHub API latest-release check for
  `arybishal/MultiSidebar` (no token in app); newer version shown
  with release notes as a numbered feature list; APK downloads
  in-app with progress and opens the Android installer
  (FileProvider + REQUEST_INSTALL_PACKAGES, unknown-sources
  permission flow included).
- v1.1.0 / versionCode 2 built and signed with the SAME keystore as
  v1.0.0 — apksigner certificate SHA-256 identical for both APKs
  (`a147fecd…def0`), so 1.1.0 installs over 1.0.0 with no uninstall
  and logins kept. APK: `MultiSidebar-v1.1.0.apk` (5.1 MB).
  The user installs 1.1.0 manually once; future updates are in-app.
- Keystore backed up to the verified-private `arybishal/App-Keystores`
  repo under `MultiSidebar/` (base64 + properties + restore README),
  read-back verified. Never in the public repo.
- BLOCKED on publishing: connector `create_repository` → 403
  "Resource not accessible by integration", and no MCP tool exists
  for create-release/upload-asset/topics. Repo does not exist yet,
  so source push + release v1.1.0 still need the browser route +
  user approving the repo in the Muse GitHub App selection.
  Exact steps, description/topics, 29-file push list and release
  notes: `GITHUB_PUBLISH.md` + `RELEASE_NOTES_v1.1.0.md`.
  Until the release exists, the in-app check simply finds nothing.
- Still untested: real-device login and the first real in-app
  update (needs the published release + phone test).

## v2.0.0 — modern tab browser (2026-12-23, user ordered build)
- Core requirement lock: multiple tabs, each tab its own separate space,
  login saved in every tab, closing the app loses nothing, reopening is
  still logged in. Tab strip is now primary UI (each tab = one account
  profile/process, same isolation as v1); sidebar drawer kept.
- muse.ai-only lock (`UrlPolicy.java`, unit-tested): muse.ai + subdomains
  load inside; official Meta/Facebook/Google login hosts only during a
  sign-in flow from muse.ai/auth/popup; other sites are offered to the
  system browser, never opened inside. Lookalike hosts rejected.
- Browser toolbar: back/forward/reload-stop/home, lock pill with current
  host, menu (find in page with count + next/prev, text size persisted,
  copy/share link, usage, app settings/lock, welcome guide, check for
  updates, clear this tab's data). Welcome sheet on first open.
- Persistence hardening: cookies flushed on page finish + onPause; each
  tab's last muse.ai page saved per slot and restored on reopen (auth /
  external URLs never restored); WebView state restore kept.
- Skipped: pull-to-refresh (risk to muse.ai scrolling, no swipe-refresh
  dependency) — reload button covers it.
- Built: `MultiSidebar-v2.0.0.apk` (5,304,663 bytes, versionCode 3,
  versionName 2.0.0, same package). apksigner cert SHA-256 identical to
  v1.1.0 (`a147fecd…def0`) — installs over it keeping logins.
  UrlPolicy unit tests 5/5 pass (run manually with JUnit; the Gradle test
  worker fails in this VM because the local Maven mirror lacks the
  hamcrest jar — test source + dependency are in the project and resolve
  on real Maven Central). Release notes: `RELEASE_NOTES_v2.0.0.md`.
- Still unverified: launch + real muse.ai login on a phone (no device
  here). GitHub push/release still blocked pending the user adding
  MultiSidebar to the Muse GitHub App selection; no token embedded.

## v2.1.0 — approved black/white UI design (2026-12-23, user approved prototype)
- User approved the `multi-sidebar-ui-prototype` Space design ("Man paryo,
  yo design app ma hala") after asking where the browsers are — each tab
  must clearly be a different Muse account. Applied to the app: strict
  black text / white background / grays only (all green #506930 and every
  colour accent removed from UI, theme and launcher icon; stored account
  colours ignored, palette now grayscale).
- "Account browsers" header + tab strip: black avatar, readable name,
  separate-login status per tab, active tab black-filled/white text, sticky
  + add button. Lock pill (account + host) under the tabs.
- Bottom one-thumb toolbar (back/forward/reload/home/▦ overview with
  count/menu), movable top/bottom in Settings (persisted, activity
  recreates; login/session unaffected).
- All-spaces overview screen (cards: name, separate-login status, host,
  tap to open, long-press options, add card) from toolbar and sidebar.
- Bottom sheets: browser menu, tab long-press (rename/pin/remove with
  only-this-tab warning), text size, settings (app lock, toolbar
  position, text size, how tabs work, safety, updates, about), welcome.
  Pin support added (pinned tabs first, persisted in accounts.json).
- Max accounts capped at 8 per user direction 2026-12-23 ("8 ota samma");
  existing accounts beyond 8 are kept, physical profile slots stay 12.
- All v2.0.0 function kept (isolation, muse.ai allowlist, persistence,
  upload/download, mic/camera, popup auth, app lock, updater, find,
  text size). UrlPolicy tests 5/5. Release notes:
  `RELEASE_NOTES_v2.1.0.md`. Screenshot comparison against the prototype
  is owed (prototype source not read; implemented from brief).
- Still unverified: launch + real muse.ai login on a phone. GitHub
  push/release still blocked pending repo access; no token embedded.

### v2.1.0 video-matched expansion (2026-12-23, user video reference)
- Structure matched to reference video with own Multi Sidebar branding
  (no copied name/logo/mascot/telegram): Home dashboard (stats total/8,
  connected, keep-alive; Quick Actions Accounts/Voice/Prompts/Themes/
  Sounds/Automation; search + All/Work/Personal/Labour chips; account
  cards with Current/Inactive, category, connected/session, last active,
  keep-alive, voice + options), bottom nav Home/Accounts/Library/Settings (v2.2.6; More renamed Library with 120 prompts, Tools kept inside).
- Settings: language (English), support, background watch, fast preload,
  notifications, sounds, battery unrestricted + notification settings
  shortcuts, theme White/Black/Auto (app chrome), app lock, quick
  messages, camera/all access, backup export/import JSON (names/settings/
  prompts only, never sessions), safety, updates, version.
- Library Tools: Help/FAQ, Accounts & Sync, Dashboard, Account health (local,
  labelled), Prompt Library (save/search-by-list/copy/delete/export +
  ready prompts), Quick messages (copy-paste, no auto-typing), Reminders
  (local alarm notifications), Focus Timer 25/5, Themes, Sounds, Backup.
  Art gallery omitted (no real content source; not faked).
- Account screen: status in browser menu; top tab strip is the account
  switcher (bottom dock removed in v2.2.5 as a duplicate).
- Background watch = honest foreground status service listing accounts;
  NO message detection/scraping/injection (web version has no official
  push; UI says so). Fast preload warms profile store entries.
- Built: MultiSidebar-v2.1.0.apk 5,412,999 bytes, versionCode 4,
  versionName 2.1.0, cert SHA-256 identical to v2.0.0. UrlPolicy 5/5.
  Build used local Maven mirror offline; settings.gradle.kts restored
  to standard repositories afterwards.
- Unverified without device: launch, real login, foreground service,
  reminders, backup file picker, tab switching feel.

## v2.2.0 — Option 6 complete redesign (2026-12-23, user: "Yes i like it buiild this")
- User rejected v2.1.0 UI from screenshot; 5 prototypes + Option 6 exact
  reference style; user locked Option 6. Lavender bg, white 20dp cards,
  purple-blue gradient, pastel icons, mascot avatars, floating bottom nav.
- Icon: Mascot Icon 3 (three plush mascots + browser tabs,
  design/app-icon-mascot-3.webp) adaptive + legacy; in-app mascot same art.
- UX locks: fullscreen on open, one back never exits (web back -> Home ->
  double-back exit), selecting options never scrolls to top, Muse AI
  browser at top, visible rename pencil, haptics/transitions/pull-refresh.
- Engine unchanged: 8 isolated muse.ai-only account spaces, saved logins,
  same package/signing key, versionCode 5 / 2.2.0.

## v2.2.5 — duplicate dock removed (2026-12-23)
- User circled bottom account dock in screenshot: it duplicated top tabs,
  was cut off, ate browser space. Removed entirely; WebView to bottom
  edge (gesture-safe inset only). Home bottom navbar stays.
- URL pill/bar removed entirely (user: hide URL at top); icon controls
  merged into tab-strip row. Allowlist unchanged internally.
- Rename remains: tab long-press, browser menu, overview, card pencil.
