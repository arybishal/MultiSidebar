package com.arybishal.multisidebar;

import static org.junit.Assert.*;
import org.junit.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class FullBackupCryptoTest {
    @Test public void encryptDecryptRoundtrip() {
        byte[] plain = "cookies-and-sessions".getBytes(StandardCharsets.UTF_8);
        byte[] enc = FullBackupCrypto.INSTANCE.encrypt(plain, "secret123".toCharArray());
        assertFalse(new String(enc, StandardCharsets.ISO_8859_1).contains("cookies"));
        byte[] dec = FullBackupCrypto.INSTANCE.decrypt(enc, "secret123".toCharArray());
        assertArrayEquals(plain, dec);
    }

    @Test(expected = Exception.class)
    public void wrongPasswordFails() {
        byte[] enc = FullBackupCrypto.INSTANCE.encrypt(
            "x".getBytes(StandardCharsets.UTF_8), "right-pass".toCharArray());
        FullBackupCrypto.INSTANCE.decrypt(enc, "wrong-pass".toCharArray());
    }

    @Test public void zipAndStreamRoundtrip() throws Exception {
        List<kotlin.Pair<String, byte[]>> entries = Arrays.asList(
            new kotlin.Pair<>("meta.json", "{}".getBytes(StandardCharsets.UTF_8)),
            new kotlin.Pair<>("data/app_webview_profile1_g1/Default/Cookies",
                "fake-cookie-db".getBytes(StandardCharsets.UTF_8)));
        byte[] zip = FullBackupCrypto.INSTANCE.zip(entries);
        ByteArrayOutputStream encOut = new ByteArrayOutputStream();
        FullBackupCrypto.INSTANCE.encryptStream(
            new ByteArrayInputStream(zip), encOut, "pw123456".toCharArray());
        ByteArrayOutputStream decOut = new ByteArrayOutputStream();
        FullBackupCrypto.INSTANCE.decryptStream(
            new ByteArrayInputStream(encOut.toByteArray()), decOut,
            "pw123456".toCharArray());
        List<kotlin.Pair<String, byte[]>> back =
            FullBackupCrypto.INSTANCE.unzip(decOut.toByteArray());
        assertEquals(2, back.size());
        assertEquals("data/app_webview_profile1_g1/Default/Cookies",
            back.get(1).getFirst());
        assertEquals("fake-cookie-db",
            new String(back.get(1).getSecond(), StandardCharsets.UTF_8));
    }
}
