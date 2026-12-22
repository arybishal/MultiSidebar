package com.arybishal.multisidebar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UrlPolicyTest {
    @Test public void museHostsAllowed() {
        assertEquals(UrlPolicy.ALLOW_MUSE,
                UrlPolicy.classify("https://muse.ai/chat", null));
        assertEquals(UrlPolicy.ALLOW_MUSE,
                UrlPolicy.classify("https://auth.muse.ai/login", "https://muse.ai"));
        assertEquals(UrlPolicy.ALLOW_MUSE,
                UrlPolicy.classify("https://muse.ai", "https://www.facebook.com/login"));
    }

    @Test public void lookalikeHostsBlocked() {
        assertEquals(UrlPolicy.EXTERNAL,
                UrlPolicy.classify("https://muse.ai.evil.com/", "https://muse.ai"));
        assertEquals(UrlPolicy.EXTERNAL,
                UrlPolicy.classify("https://notmuse.ai/", "https://muse.ai"));
        assertEquals(UrlPolicy.EXTERNAL,
                UrlPolicy.classify("https://muse.ai@evil.com/", "https://muse.ai"));
    }

    @Test public void authHostsOnlyFromLoginFlow() {
        assertEquals(UrlPolicy.ALLOW_AUTH,
                UrlPolicy.classify("https://accounts.google.com/o/oauth2", "https://auth.muse.ai"));
        assertEquals(UrlPolicy.ALLOW_AUTH,
                UrlPolicy.classify("https://www.facebook.com/dialog/oauth", null));
        assertEquals(UrlPolicy.ALLOW_AUTH,
                UrlPolicy.classify("https://www.meta.com/login", "https://muse.ai"));
        // A random page must not be able to open Facebook inside the app.
        assertEquals(UrlPolicy.EXTERNAL,
                UrlPolicy.classify("https://www.facebook.com/", "https://example.com"));
    }

    @Test public void externalLinksStayOut() {
        assertEquals(UrlPolicy.EXTERNAL,
                UrlPolicy.classify("https://www.youtube.com/watch?v=x", "https://muse.ai/chat"));
        assertEquals(UrlPolicy.EXTERNAL,
                UrlPolicy.classify("tel:+123", "https://muse.ai"));
    }

    @Test public void restorableOnlyMuseHttps() {
        assertTrue(UrlPolicy.isRestorable("https://muse.ai/chat/abc"));
        assertFalse(UrlPolicy.isRestorable("https://auth.muse.ai/login"));
        assertFalse(UrlPolicy.isRestorable("https://www.facebook.com/"));
        assertFalse(UrlPolicy.isRestorable("http://muse.ai/"));
        assertFalse(UrlPolicy.isRestorable(null));
    }
}
