package app.words;

import static app.words.Input.*;

record WordItem(String word, String ipa, String meaning, String source, String exchange) {
    static String clean(String s, int max) {
        if (s == null)
            return "";
        if (s.length() > max)
            throw bad("字段过长");
        return s.strip();
    }
}
