package com.spareparts.inventory.service;

import java.util.*;

/** Offline text understanding: intent detection and typo-tolerant matching. No network calls. */
public final class LocalMatcher {
    public enum Intent { GREETING, HELP, ASSIST, TOP, ORDER, SEARCH }

    private static final Set<String> STOP = new HashSet<>(Arrays.asList(("a an the is are do does you have has of for in on to me my i we "
            + "show find search check stock price rate cost available availability need want please tell give any much how what "
            + "order buy invoice bill part parts hai kya ka ki ke chahiye dikhao batao kitna aahe ahe pahije dakhva kiti "
            + "है क्या का की के चाहिए दिखाओ बताओ कितना कीमत दाम भाव स्टॉक उपलब्ध आहे पाहिजे दाखवा किती किंमत").split(" ")));
    private static final Map<String, String> WORDS = new HashMap<>();
    static {
        String[] pairs = {"ब्रेक=brake", "क्लच=clutch", "ऑइल=oil", "ऑयल=oil", "तेल=oil", "फिल्टर=filter", "चेन=chain",
                "बैटरी=battery", "बॅटरी=battery", "टायर=tyre", "tire=tyre", "प्लग=plug", "केबल=cable", "लाइट=light", "पैड=pad", "पॅड=pad"};
        for (String p : pairs) WORDS.put(p.split("=")[0], p.split("=")[1]);
    }

    private LocalMatcher() {}

    public static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        for (String w : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{M}\\p{N}-]+")) {
            if (w.length() < 2 || STOP.contains(w)) continue;
            w = WORDS.getOrDefault(w, w);
            if (w.length() > 3 && w.endsWith("s")) w = w.substring(0, w.length() - 1);
            out.add(w);
        }
        return out;
    }

    public static Intent intent(String text) {
        String t = " " + text.toLowerCase(Locale.ROOT).replaceAll("[!?.,]", " ").trim() + " ";
        if (has(t, "need assistance", "help support", "talk to admin", "मदद चाहिए", "सहायता", "मदत हवी")) return Intent.ASSIST;
        if (t.matches(" (hi|hii|hello|hey|namaste|नमस्ते|नमस्कार|thanks|thank you) ")) return Intent.GREETING;
        if (has(t, " help ", "what can you do")) return Intent.HELP;
        if (has(t, "top selling", "best selling", "trending", "recommend", "popular")) return Intent.TOP;
        if (has(t, " order", " buy ", "invoice", " bill", "ऑर्डर", "बिल")) return Intent.ORDER;
        return Intent.SEARCH;
    }

    private static boolean has(String t, String... keys) {
        for (String k : keys) if (t.contains(k)) return true;
        return false;
    }

    /** Higher is better; 0 means no match. */
    public static int score(List<String> query, String name, String partNumber) {
        String pn = partNumber == null ? "" : partNumber.toLowerCase(Locale.ROOT);
        List<String> nameWords = words(name == null ? "" : name);
        int total = 0;
        for (String q : query) {
            if (!pn.isEmpty() && pn.equals(q)) { total += 20; continue; }
            if (q.length() > 3 && pn.contains(q)) { total += 8; continue; }
            int best = 0;
            for (String n : nameWords) {
                if (n.equals(q)) best = 5;
                else if (q.length() > 2 && n.startsWith(q)) best = Math.max(best, 3);
                else if (q.length() > 3 && oneEditApart(q, n)) best = Math.max(best, 2);
            }
            total += best;
        }
        return total;
    }

    private static boolean oneEditApart(String a, String b) {
        if (Math.abs(a.length() - b.length()) > 1) return false;
        int i = 0, j = 0, edits = 0;
        while (i < a.length() && j < b.length()) {
            if (a.charAt(i) == b.charAt(j)) { i++; j++; continue; }
            if (++edits > 1) return false;
            if (a.length() > b.length()) i++;
            else if (a.length() < b.length()) j++;
            else { i++; j++; }
        }
        return edits + (a.length() - i) + (b.length() - j) <= 1;
    }
}
