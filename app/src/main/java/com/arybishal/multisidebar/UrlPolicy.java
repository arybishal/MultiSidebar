package com.arybishal.multisidebar;

import java.net.URI;
import java.util.Locale;

/**
 * muse.ai-only navigation policy (pure logic, unit-tested).
 * Inside the app only muse.ai (and subdomains) may load, plus official
 * Meta/Facebook/Google login hosts during sign-in. Everything else is
 * external and must be offered to the system browser instead.
 */
public final class UrlPolicy {
    public static final int ALLOW_MUSE = 0;
    public static final int ALLOW_AUTH = 1;
    public static final int EXTERNAL = 2;
    public static final int BLOCK = 3;

    private UrlPolicy() {}

    public static String hostOf(String url) {
        if (url == null) return null;
        try {
            String host = new URI(url.trim()).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isHostOrSub(String host, String domain) {
        return host != null && (host.equals(domain) || host.endsWith("." + domain));
    }

    public static boolean isMuseHost(String host) {
        return isHostOrSub(host, "muse.ai");
    }

    /** Official sign-in hosts only — never general browsing. */
    public static boolean isAuthHost(String host) {
        if (host == null) return false;
        return host.equals("accounts.google.com")
                || isHostOrSub(host, "facebook.com")
                || isHostOrSub(host, "meta.com");
    }

    /**
     * Classify a navigation. Auth hosts are allowed only when the flow
     * comes from muse.ai / an auth page / a fresh popup (currentUrl null),
     * so a chat link can never turn the app into a Facebook browser.
     */
    public static int classify(String targetUrl, String currentUrl) {
        if (targetUrl == null) return BLOCK;
        String t = targetUrl.trim().toLowerCase(Locale.ROOT);
        if (t.startsWith("about:") || t.startsWith("blob:") || t.startsWith("data:")) {
            return ALLOW_MUSE;
        }
        if (!t.startsWith("https://") && !t.startsWith("http://")) return EXTERNAL;
        String host = hostOf(targetUrl);
        if (host == null) return BLOCK;
        if (isMuseHost(host)) return ALLOW_MUSE;
        if (isAuthHost(host)) {
            String cur = hostOf(currentUrl);
            if (cur == null || isMuseHost(cur) || isAuthHost(cur)) return ALLOW_AUTH;
            return EXTERNAL;
        }
        return EXTERNAL;
    }

    /** Only muse.ai pages may be restored as a profile's last page. */
    public static boolean isRestorable(String url) {
        if (url == null) return false;
        String t = url.trim().toLowerCase(Locale.ROOT);
        String host = hostOf(url);
        return t.startsWith("https://") && isMuseHost(host)
                && !"auth.muse.ai".equals(host);
    }
}
