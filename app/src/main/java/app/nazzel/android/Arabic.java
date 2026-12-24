package app.nazzel.android;

import java.util.Locale;

/**
 * Search that matches Arabic the way people type it.
 *
 * A title saved as "محاضرة" has to be found by "محاضره", "أحمد" by "احمد", and
 * the same goes for the letter-stretching dash and the vowel marks that come
 * along when text is copied out of a PDF. Both sides of a comparison are folded
 * the same way, so the search matches what the person meant rather than what was
 * stored. English is only lowercased.
 */
public final class Arabic {

    private Arabic() {
    }

    public static String fold(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '\u0622': // alef with madda
                case '\u0623': // alef with hamza above
                case '\u0625': // alef with hamza below
                case '\u0671': // alef wasla
                    out.append('\u0627');
                    break;
                case '\u0649': // alef maqsura
                case '\u0626': // yeh with hamza
                    out.append('\u064A');
                    break;
                case '\u0629': // teh marbuta
                    out.append('\u0647');
                    break;
                case '\u0624': // waw with hamza
                    out.append('\u0648');
                    break;
                case '\u0640': // tatweel
                    break;
                default:
                    // Vowel marks, tanween, shadda, sukun and the superscript alef
                    // are decoration: they change nothing about which word this is.
                    if (c >= '\u064B' && c <= '\u065F') break;
                    if (c == '\u0670') break;
                    // Arabic-Indic digits read as plain ones.
                    if (c >= '\u0660' && c <= '\u0669') {
                        out.append((char) ('0' + (c - '\u0660')));
                        break;
                    }
                    if (c >= '\u06F0' && c <= '\u06F9') {
                        out.append((char) ('0' + (c - '\u06F0')));
                        break;
                    }
                    out.append(Character.toLowerCase(c));
                    break;
            }
        }
        return out.toString().toLowerCase(Locale.US);
    }

    /** True when `haystack` contains `needle`, both folded. */
    public static boolean contains(String haystack, String foldedNeedle) {
        if (foldedNeedle == null || foldedNeedle.isEmpty()) return true;
        return fold(haystack).contains(foldedNeedle);
    }
}
