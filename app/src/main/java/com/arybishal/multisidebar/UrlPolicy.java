package com.arybishal.multisidebar;

import java.net.URI;
import java.util.Locale;

/**
 * Universal navigation policy (pure logic, unit-tested).
 * Each category has an allowed domain (its URL host) and a policy:
 * Strict, Login-friendly (default), Ask, or Open. Login-friendly also
 * allows official sign-in/captcha hosts during a login flow, because
 * real logins redirect to Google/Apple/Microsoft/Facebook.
 * The legacy muse.ai classify() is kept for compatibility/tests.
 */
public final class UrlPolicy {
    public static final int ALLOW_MUSE = 0;
    public static final int ALLOW_AUTH = 1;
    public static final int EXTERNAL = 2;
    public static final int BLOCK = 3;

    // decide() results
    public static final int ALLOW = 0;
    public static final int ASK_EXTERNAL = 1;
    public static final int BLOCK_NAV = 2;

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
        return host != null && domain != null
                && (host.equals(domain) || host.endsWith("." + domain));
    }

    /** Domain of a URL: host with a leading www. stripped. */
    public static String domainOf(String url) {
        String host = hostOf(url);
        if (host == null) return null;
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    public static boolean isMuseHost(String host) {
        return isHostOrSub(host, "muse.ai");
    }

    /** Official sign-in / captcha hosts only - never general browsing. */
    public static boolean isAuthHost(String host) {
        if (host == null) return false;
        return host.equals("accounts.google.com")
                || host.equals("appleid.apple.com")
                || host.equals("login.microsoftonline.com")
                || host.equals("login.live.com")
                || isHostOrSub(host, "facebook.com")
                || isHostOrSub(host, "meta.com")
                || host.equals("www.google.com")
                || host.equals("www.recaptcha.net")
                || host.equals("hcaptcha.com")
                || host.endsWith(".hcaptcha.com")
                || host.equals("challenges.cloudflare.com");
    }

    /**
     * Universal decision for a space in a category.
     * allowedDomain is the category URL domain; policy is one of
     * Strict, Login-friendly, Ask, Open.
     */
    public static int decide(String targetUrl, String currentUrl,
                             String allowedDomain, String policy) {
        if (targetUrl == null) return BLOCK_NAV;
        String t = targetUrl.trim().toLowerCase(Locale.ROOT);
        if (t.startsWith("about:") || t.startsWith("blob:") || t.startsWith("data:")) {
            return ALLOW;
        }
        if (!t.startsWith("https://") && !t.startsWith("http://")) return ASK_EXTERNAL;
        String host = hostOf(targetUrl);
        if (host == null) return BLOCK_NAV;
        String p = policy == null ? "Login-friendly" : policy;
        if ("Open".equals(p)) return ALLOW;
        String domain = allowedDomain == null ? null
                : allowedDomain.toLowerCase(Locale.ROOT);
        if (domain != null && domain.startsWith("www.")) domain = domain.substring(4);
        if (isHostOrSub(host, domain)) return ALLOW;
        if ("Strict".equals(p) || "Ask".equals(p)) return ASK_EXTERNAL;
        // Login-friendly: auth hosts only from the category site, an auth
        // page, or a fresh popup - a random page cannot open them inside.
        if (isAuthHost(host)) {
            String cur = hostOf(currentUrl);
            if (cur == null || isHostOrSub(cur, domain) || isAuthHost(cur)) return ALLOW;
        }
        return ASK_EXTERNAL;
    }

    /** Legacy muse.ai classification (kept for existing callers/tests). */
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

    /** A space's last page may be restored if https and not an auth page,
     *  so reopening lands on the site itself, already signed in. */
    public static boolean isRestorable(String url) {
        if (url == null) return false;
        String t = url.trim().toLowerCase(Locale.ROOT);
        String host = hostOf(url);
        if (!t.startsWith("https://") || host == null) return false;
        if (host.startsWith("auth.")) return false;
        return !isAuthHost(host);
    }

    /** Restorable for a category: https page on the category domain. */
    public static boolean isRestorableFor(String url, String allowedDomain) {
        if (url == null) return false;
        String t = url.trim().toLowerCase(Locale.ROOT);
        String host = hostOf(url);
        if (!t.startsWith("https://") || host == null) return false;
        if (host.startsWith("auth.")) return false;
        String domain = allowedDomain == null ? null
                : allowedDomain.toLowerCase(Locale.ROOT);
        if (domain != null && domain.startsWith("www.")) domain = domain.substring(4);
        return isHostOrSub(host, domain);
    }
}
