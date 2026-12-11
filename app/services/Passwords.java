package services;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Password hashing with PBKDF2 (built into Java, no extra libraries). */
public final class Passwords {
    private Passwords() {}

    private static final SecureRandom RNG = new SecureRandom();
    private static final int ITERATIONS = 120_000;

    public static String newSalt() {
        byte[] s = new byte[16];
        RNG.nextBytes(s);
        return Base64.getEncoder().encodeToString(s);
    }

    public static String hash(String password, String salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), Base64.getDecoder().decode(salt), ITERATIONS, 256);
            byte[] h = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return Base64.getEncoder().encodeToString(h);
        } catch (Exception e) {
            throw new IllegalStateException("Password hashing is not available", e);
        }
    }

    public static boolean matches(String password, String salt, String expected) {
        if (salt == null || salt.isEmpty() || expected == null || expected.isEmpty()) return false;
        return MessageDigest.isEqual(hash(password, salt).getBytes(), expected.getBytes());
    }

    /** A long random secret for email links. */
    public static String newToken() {
        byte[] b = new byte[32];
        RNG.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    /** Tokens are stored only as a SHA-256 hash, so a database leak doesn't expose working links. */
    public static String sha256(String s) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(h);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** A readable temporary password, e.g. for an admin reset. */
    public static String tempPassword() {
        String chars = "abcdefghjkmnpqrstuvwxyz23456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) sb.append(chars.charAt(RNG.nextInt(chars.length())));
        return sb.toString();
    }
}
