package services;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/** Checks uploaded photos and turns them into stored bytes. */
final class Photos {
    private Photos() {}

    static final int MAX_BYTES = 800_000;
    private static final SecureRandom RNG = new SecureRandom();

    record Decoded(String mime, byte[] data) {}

    /** Accepts "data:image/...;base64,..." from the page. Only real JPEG, PNG or WebP files pass. */
    static Decoded decode(String dataUrl) {
        if (dataUrl == null || !dataUrl.startsWith("data:image/") || dataUrl.length() > MAX_BYTES * 4 / 3 + 100) {
            throw new ApiException("That photo can't be used. Try a JPG or PNG under 800 KB.");
        }
        int comma = dataUrl.indexOf(";base64,");
        if (comma < 0) throw new ApiException("That photo can't be used.");
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(dataUrl.substring(comma + 8));
        } catch (IllegalArgumentException e) {
            throw new ApiException("That photo can't be used.");
        }
        if (bytes.length > MAX_BYTES) throw new ApiException("That photo is too big. Try a smaller one.");
        String mime = sniff(bytes);
        if (mime == null) throw new ApiException("That photo can't be used. Try a JPG or PNG.");
        return new Decoded(mime, bytes);
    }

    private static String sniff(byte[] b) {
        if (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "image/jpeg";
        if (b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
        if (b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
            && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "image/webp";
        return null;
    }

    static String newId() {
        byte[] b = new byte[16];
        RNG.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    static boolean validId(String id) {
        return id != null && id.matches("[0-9a-f]{32}");
    }
}
