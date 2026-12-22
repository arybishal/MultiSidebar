# Multi Sidebar v1.0.0 — First test on your phone

APK: `MultiSidebar-v1.0.0.apk` (signed release; future updates install
over it without uninstalling, so logins stay).

1. Install the APK (allow "install unknown apps" if Android asks).
2. Open **Multi Sidebar**. You should see Account 1–6 in a clean white
   sidebar. Long-press **Account 1** → Rename → e.g. "Mr. Pattern".
   Rename the others the same way. (Add more with **+ Add account**,
   up to 12.)
3. Tap the first account. The official **muse.ai** page opens; check
   the top bar shows `muse.ai` / `auth.muse.ai`. Sign in yourself with
   that account's **email/phone + code** (avoid "Continue with
   Facebook/Google" — those are blocked inside WebViews by Meta/Google).
4. Open the sidebar (☰ top-left, or swipe from the left edge), tap the
   second account, sign in with the second account the same way.
5. Switch back and forth via the sidebar: each account should open
   already signed in, as itself, with its own chats.
6. Close the app fully (swipe from recents), reopen, tap each account —
   sessions should still be signed in.
7. Inside an account, check muse.ai's own menu for chats / new chat /
   Settings → Usage. The ⋮ menu in our top bar has Home, Reload,
   Accounts, Usage & subscription, and Clear this account's data.
8. Optional: sidebar → **App settings** → turn **App lock** on (uses
   your phone PIN/fingerprint).
9. Try a voice note / photo attach inside a chat — Android should ask
   microphone/camera permission once per account.

If sign-in is blocked on the official page (error screen instead of the
code entry), screenshot it and send it back — do not keep retrying.
That would mean Meta is refusing the WebView on this phone, and we
decide the next step from the exact error. No workaround tricks will
be used, to protect the accounts.
