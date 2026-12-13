package services;

/** Decides whether a listing, a profile photo or a reported member is OK. See {@link AiJudge}. */
public interface Judge {

    /** allow, hide or suspend, with a short reason the member can read. */
    record Verdict(String action, String reason) {
        public static final Verdict ALLOW = new Verdict("allow", "");
    }

    /** One photo to look at (may be null). */
    record Photo(String mime, byte[] data) {}

    /** True when an AI service is connected. Without it, only the fixed rules apply. */
    boolean live();

    Verdict listing(String text, java.util.List<Photo> photos);

    Verdict profilePhoto(Photo photo);

    Verdict reports(String listing, Photo photo, String reports, String history);

    Verdict appeal(String listing, Photo photo, String hiddenReason, String history);
}
