package com.iflytek.skillhub.service.governance.ingest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

/** Domain-separated, high-entropy bearer credentials using the API token SHA-256 storage scheme. */
public final class SourceToken {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String PREFIX = "shg_";
    private static final Pattern FORMAT = Pattern.compile(PREFIX + "[A-Za-z0-9_-]{43}");

    private SourceToken() {}

    static String issue() {
        byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }

    public static boolean validFormat(String secret) {
        return secret.length() == 47 && FORMAT.matcher(secret).matches();
    }

    public static String hash(String secret) {
        return sha256(secret.getBytes(StandardCharsets.US_ASCII));
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
