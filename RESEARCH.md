# Research — Multi Sidebar v1.0.0 (2026-12-20)

Goal: one Android app, sidebar of account names, tap a name and that
Muse account opens, each account staying logged in separately, in the
way least likely to cause account problems.

## 1. Isolation method: multi-process + per-profile data directory (chosen)

**AndroidX WebKit multi-profile** (`ProfileStore`, `WebViewCompat.setProfile`,
added in webkit 1.9.0) gives each profile its own cookies/storage, but it
only works when the device's WebView supports `WebViewFeature.MULTI_PROFILE`
(recent, multi-process WebView); on unsupported devices it throws / falls
back to the shared default profile, which would silently mix accounts.
Source: https://developer.android.com/jetpack/androidx/releases/webkit

**Chosen instead: one process per account** (`:profile1` … `:profile12` in
the manifest) with `WebView.setDataDirectorySuffix("profile<slot>_g<gen>")`
called in `Application.onCreate` before any WebView exists in that process.
Android's own docs: each data directory can be used by only one process,
different processes cannot share WebView data (cookies, HTTP cache, storage
live in separate directories), and the suffix must be set before any
WebView/android.webkit use in the process.
Sources:
- https://developer.android.com/reference/kotlin/androidx/webkit/ProcessGlobalConfig
- https://learn.microsoft.com/en-us/dotnet/api/android.webkit.webview.setdatadirectorysuffix?view=net-android-34.0

This works on every Android 9+ device (minSdk 28), needs no extra library,
and isolation is physical (separate directories), not just a cookie jar
split. The generation number changes when a slot is removed and re-added,
so a new account can never inherit a removed account's session. The main
(launcher) process never creates a WebView (`WebView.disableWebView()`).

## 2. Login inside a WebView — what is blocked and what is not

- **Google sign-in in embedded WebViews is blocked by Google policy**
  (Error 403 `disallowed_useragent`, enforced since 2021). UA spoofing to
  evade it is explicitly not done here.
  Sources: https://appinstitute.com/google-sign-in-not-working-in-app/ ·
  https://mojoauth.com/blog/in-app-browser-login-passkeys-oauth-magic-links
- **Facebook Login in app-owned Android WebViews is no longer supported**
  (deprecated Oct 2021; Meta directs to native app / Custom Tabs). So a
  "Continue with Facebook/Instagram" path may fail inside this app.
  Source: https://discovergit.app/repo/meta/facebook-android-sdk
- **Muse sign-in itself is a Meta account sign-in on muse.ai**: the page
  asks for mobile number or email, then a verification code
  (auth.muse.ai). That first-party email/phone + code path is the one to
  use in each profile; it is not Google/Facebook OAuth.
  Sources: https://siftwire.net/muse-ai/muse-ai-login/ ·
  https://www.runmie.com/en/how-to-log-in-to-muse-ai/
- Honest limit: whether Meta's auth pages accept this WebView on the
  user's exact phone can only be confirmed by the first on-device test.
  There is no legitimate fallback that keeps 5–6 isolated sessions if
  Meta blocks it (Custom Tabs share the browser's single cookie store).
  The app does not work around any block.

## 3. In-account features (tabs, chats, new chat, usage, settings)

These are muse.ai's own web-app screens inside each isolated profile —
the shell stays slim (top bar + accounts drawer) and does not overlay,
strip, inject script into, or scrape the page. Per public sources:
usage is shown inside muse.ai via its Menu → Settings → Usage (there is
no standalone /usage URL), and subscription settings open at the
verified route https://muse.ai/subscriptions (also in Meta's Muse
docs). The app's menu therefore quick-links only Home and
Usage & subscription; chats/new chat/settings are whatever muse.ai
itself shows the logged-in user. If the mobile web UI hides some tabs
that the native app has, that is a muse.ai web limit this app cannot
honestly fake.
Sources: https://myquota.ai/guides/muse-usage-limit ·
https://getmusehelp.com/muse-paid-plan/

## 4. Ban-risk honesty

This design minimises risk: the user's own accounts, official pages
only, user signs in themselves, no password/token capture, no JS
injection, no scraping, no automation, no UA/fingerprint spoofing, no
proxies, own app name/icon/UI. **Nobody can guarantee zero ban risk.**
Whether holding 5–6 accounts is acceptable depends on Meta's policies
and on how the accounts were created and are used; that is outside this
app's control. Push notifications like the official app do not work in
a WebView shell.
