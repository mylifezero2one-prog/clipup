package services;

import java.util.List;
import java.util.regex.Pattern;

/** What may be traded on ClipUp. The page checks this too, but the server has the final say. */
public final class ContentRules {
    private ContentRules() {}

    private static final int CI = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;

    private record Rule(String message, Pattern pattern) {}

    private static final List<Rule> BAN = List.of(
        new Rule("Sexual or adult items are not allowed on clipup.",
            Pattern.compile("\\b(sex(ual)?\\s?toys?|adult\\s?toys?|vibrators?|dildos?|porn\\w*|erotic\\w*|nsfw|fetish\\w*|escorts?)\\b", CI)),
        new Rule("Firearms, ammunition and explosives are not allowed on clipup.",
            Pattern.compile("\\b(guns?|firearms?|pistols?|rifles?|revolvers?|shotguns?|handguns?|ammo|ammunition|bullets?|grenades?|explosives?|bombs?|dynamite)\\b", CI)),
        new Rule("Illegal drugs are not allowed on clipup.",
            Pattern.compile("\\b(cocaine|heroin|meth|methamphetamine|marijuana|cannabis|weed|mdma|ecstasy|opium|drugs?)\\b", CI)),
        new Rule("Stolen, fake or counterfeit goods are not allowed on clipup.",
            Pattern.compile("\\b(stolen|counterfeit|forged|fake\\s+(id|passport|money|currency))\\b", CI)),
        new Rule("Weapons made to hurt people are not allowed on clipup.",
            Pattern.compile("\\b(switchblades?|flick\\s?knives?|butterfly\\s?knives?|brass\\s?knuckles?|knuckle\\s?dusters?|throwing\\s?(stars?|knives)|shurikens?|tasers?|stun\\s?guns?|pepper\\s?spray)\\b", CI))
    );

    private static final Pattern RESTRICTED = Pattern.compile(
        "\\b(swords?|katanas?|sabres?|sabers?|daggers?|knife|knives|machetes?|blades?|scimitars?|rapiers?|bayonets?|axes?|hatchets?|tomahawks?|kukri|khukuri)\\b", CI);

    private static final Pattern OK_TOOLS = Pattern.compile(
        "\\b(glue|nail|heat|water|staple|spray|caulk(ing)?|grease|soldering|hot[\\s-]glue)\\s+guns?\\b", CI);
    private static final Pattern OK_GARDEN = Pattern.compile("\\bweed\\s+(trimmer|whacker|eater|killer)s?\\b", CI);
    private static final Pattern OK_BATH = Pattern.compile("\\bbath\\s+bombs?\\b", CI);

    private static String clean(String t) {
        String x = OK_TOOLS.matcher(t).replaceAll("");
        x = OK_GARDEN.matcher(x).replaceAll("");
        return OK_BATH.matcher(x).replaceAll("");
    }

    /** The reason the text is banned, or null if it is fine. */
    public static String banned(String text) {
        String x = clean(text == null ? "" : text);
        for (Rule r : BAN) {
            if (r.pattern().matcher(x).find()) return r.message();
        }
        return null;
    }

    /**
     * Throws if the text is banned, or if it is a restricted collectible and the user
     * did not confirm the rules. Returns true when the item is restricted.
     */
    public static boolean check(String text, boolean restrictedConfirmed) {
        String b = banned(text);
        if (b != null) throw new ApiException(b);
        boolean restricted = RESTRICTED.matcher(clean(text)).find();
        if (restricted && !restrictedConfirmed) {
            throw new ApiException("This is a restricted item. Confirm it is a display or collectible piece first.");
        }
        return restricted;
    }
}
