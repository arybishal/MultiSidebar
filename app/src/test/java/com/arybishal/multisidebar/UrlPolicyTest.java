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

    @Test public void restorableHttpsNonAuth() {
        assertTrue(UrlPolicy.isRestorable("https://muse.ai/chat/abc"));
        assertTrue(UrlPolicy.isRestorable("https://chatgpt.com/c/1"));
        assertFalse(UrlPolicy.isRestorable("https://auth.muse.ai/login"));
        assertFalse(UrlPolicy.isRestorable("https://accounts.google.com/"));
        assertFalse(UrlPolicy.isRestorable("http://muse.ai/"));
        assertFalse(UrlPolicy.isRestorable(null));
        assertTrue(UrlPolicy.isRestorableFor(
                "https://www.facebook.com/me", "facebook.com"));
        assertFalse(UrlPolicy.isRestorableFor(
                "https://chatgpt.com/", "facebook.com"));
    }

    @Test public void universalDecide() {
        // Login-friendly default
        assertEquals(UrlPolicy.ALLOW, UrlPolicy.decide(
                "https://chatgpt.com/c/1", null, "chatgpt.com", "Login-friendly"));
        assertEquals(UrlPolicy.ALLOW, UrlPolicy.decide(
                "https://accounts.google.com/o/oauth2",
                "https://chatgpt.com", "chatgpt.com", "Login-friendly"));
        assertEquals(UrlPolicy.ALLOW, UrlPolicy.decide(
                "https://appleid.apple.com/auth", "https://chatgpt.com",
                "chatgpt.com", "Login-friendly"));
        assertEquals(UrlPolicy.ASK_EXTERNAL, UrlPolicy.decide(
                "https://www.youtube.com/watch", "https://chatgpt.com",
                "chatgpt.com", "Login-friendly"));
        assertEquals(UrlPolicy.ASK_EXTERNAL, UrlPolicy.decide(
                "https://chatgpt.com.evil.com/", null, "chatgpt.com", "Login-friendly"));
        // Strict blocks even auth hosts; Ask asks; Open allows.
        assertEquals(UrlPolicy.ASK_EXTERNAL, UrlPolicy.decide(
                "https://accounts.google.com/", "https://example.com",
                "example.com", "Strict"));
        assertEquals(UrlPolicy.ASK_EXTERNAL, UrlPolicy.decide(
                "https://other.com/", "https://example.com", "example.com", "Ask"));
        assertEquals(UrlPolicy.ALLOW, UrlPolicy.decide(
                "https://other.com/", "https://example.com", "example.com", "Open"));
        assertEquals(UrlPolicy.ALLOW, UrlPolicy.decide(
                "https://sub.example.com/x", null, "www.example.com", "Strict"));
    }
}
