package io.github.wicrobotics.jitbrain.util;

import java.util.Collection;

/** Helpers for "did you mean" suggestions and for turning free text into script names. */
public final class Names {
    private Names() {}

    /** The candidate closest to {@code wanted}, or null when nothing is close enough to be a likely typo. */
    public static String closest(String wanted, Collection<String> candidates) {
        // Scores are doubled edit distances, so that a match on one word of a candidate ("shot" against
        // the "shoot" of "shoot-pollen") can rank just behind an equally close match on a whole name.
        String best = null;
        int bestScore = Integer.MAX_VALUE;
        String w = wanted.toLowerCase();
        for (String candidate : candidates) {
            String c = candidate.toLowerCase();
            int score = 2 * distance(w, c);
            for (String word : c.split("-")) score = Math.min(score, 2 * distance(w, word) + 1);
            if (c.length() > w.length()) score = Math.min(score, 2 * distance(w, c.substring(0, w.length())) + 1);
            if (score < bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        int allowed = Math.max(2, wanted.length() / 3);
        return bestScore <= 2 * allowed + 1 ? best : null;
    }

    /** {@code Did you mean "x"?} or null. */
    public static String didYouMean(String wanted, Collection<String> candidates) {
        String c = closest(wanted, candidates);
        return c == null ? null : "Did you mean \"" + c + "\"?";
    }

    /** "a, b, c". (String.join is avoided because Android 7 does not have it.) */
    public static String join(Collection<String> words) {
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(w);
        }
        return sb.toString();
    }

    /** Edit distance (Levenshtein). */
    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }

    /** "Path 1" becomes "path-1": lower case, words joined by a dash, nothing else. */
    public static String slug(String text, String fallback) {
        StringBuilder sb = new StringBuilder();
        boolean dash = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 'A' && c <= 'Z') c = (char) (c - 'A' + 'a');
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
            if (ok) {
                if (dash && sb.length() > 0) sb.append('-');
                dash = false;
                sb.append(c);
            } else {
                dash = true;
            }
        }
        return sb.length() == 0 ? fallback : sb.toString();
    }

    /** True for names made of lower-case letters, digits and dashes that start with a letter. */
    public static boolean isName(String s) {
        if (s == null || s.isEmpty()) return false;
        char first = s.charAt(0);
        if (!(first >= 'a' && first <= 'z')) return false;
        for (int i = 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '_')) return false;
        }
        return true;
    }

    /** "shoot-pollen" becomes "shootPollen", for generated Java and Kotlin. */
    public static String camel(String name) {
        StringBuilder sb = new StringBuilder();
        boolean upper = false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!Character.isLetterOrDigit(c)) {
                upper = sb.length() > 0;
                continue;
            }
            sb.append(upper ? Character.toUpperCase(c) : c);
            upper = false;
        }
        if (sb.length() == 0 || !Character.isJavaIdentifierStart(sb.charAt(0))) sb.insert(0, 'x');
        return sb.toString();
    }
}
