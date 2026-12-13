package app.words;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static app.words.Input.*;
import static app.words.WordItem.clean;

import org.springframework.stereotype.Service;

@Service
class LexiconService {
    private final JdbcTemplate db;

    LexiconService(JdbcTemplate db) {
        this.db = db;
    }

    List<Map<String, Object>> sample() {
        return db.queryForList(
                "select word,ipa,meaning,source,exchange from lexicon where source='内置示例' order by word limit 12");
    }

    private static final int QUERY_BATCH_SIZE = 400;

    private boolean allowLowercase(String word) {
        return word.length() > 1 && !word.equals(word.toUpperCase(Locale.ROOT));
    }

    List<WordItem> lookup(List<String> words) {
        if (words.size() > 1000)
            throw bad("每批最多 1000 条");
        var keys = new LinkedHashSet<String>();
        for (String raw : words) {
            String word = clean(raw, 120);
            keys.add(word);
            if (allowLowercase(word))
                keys.add(word.toLowerCase(Locale.ROOT));
        }
        var exact = new HashMap<String, WordItem>();
        var byLowercase = new HashMap<String, WordItem>();
        var all = new ArrayList<>(keys);
        for (int from = 0; from < all.size(); from += QUERY_BATCH_SIZE) {
            var part = all.subList(from, Math.min(all.size(), from + QUERY_BATCH_SIZE));
            StringBuilder sql = new StringBuilder(
                    "select word,ipa,meaning,source,exchange from lexicon where word in (");
            for (int i = 0; i < part.size(); i++)
                sql.append(i == 0 ? "?" : ",?");
            sql.append(")");
            for (var row : db.queryForList(sql.toString(), part.toArray())) {
                var item = new WordItem((String) row.get("WORD"), Objects.toString(row.get("IPA"), ""),
                        Objects.toString(row.get("MEANING"), ""),
                        Objects.toString(row.get("SOURCE"), ""),
                        Objects.toString(row.get("EXCHANGE"), ""));
                exact.putIfAbsent(item.word(), item);
                byLowercase.putIfAbsent(item.word().toLowerCase(Locale.ROOT), item);
            }
        }
        var out = new ArrayList<WordItem>(words.size());
        for (String raw : words) {
            String word = clean(raw, 120);
            WordItem hit = exact.get(word);
            if (hit == null && allowLowercase(word))
                hit = byLowercase.get(word.toLowerCase(Locale.ROOT));
            out.add(hit == null ? new WordItem(word, "", "", "待补全", "")
                    : new WordItem(word, hit.ipa(), hit.meaning(), hit.source(), hit.exchange()));
        }
        return out;
    }
}
