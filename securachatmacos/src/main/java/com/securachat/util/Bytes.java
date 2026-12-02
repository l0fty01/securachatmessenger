package com.securachat.util;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Мелкие утилиты кодирования. */
public final class Bytes {
    private Bytes() {}

    public static String b64(byte[] b) { return Base64.getEncoder().encodeToString(b); }
    public static byte[] unb64(String s) { return Base64.getDecoder().decode(s); }

    public static String b64url(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }
    public static byte[] unb64url(String s) { return Base64.getUrlDecoder().decode(s); }

    public static byte[] utf8(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    public static String str(byte[] b) { return new String(b, StandardCharsets.UTF_8); }

    public static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(Character.forDigit((x >> 4) & 0xf, 16)).append(Character.forDigit(x & 0xf, 16));
        return sb.toString();
    }
}
