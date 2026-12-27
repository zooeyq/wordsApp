package app.words;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static app.words.Input.*;
import static app.words.WordItem.clean;

import org.springframework.stereotype.Service;

@Service
class WordListService {
    private final JdbcTemplate db;

    WordListService(JdbcTemplate db) {
        this.db = db;
    }

    private void requireOwner(long id, long userId) {
        if (db.queryForObject("select count(*) from lists where id=? and uid=?", Integer.class, id,
                userId) == 0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "词表不存在");
    }

    List<Map<String, Object>> lists(long userId) {
        return db.queryForList(
                "select l.id,l.name,count(e.id) as total from lists l left join entries e on e.lid=l.id where l.uid=? group by l.id,l.name order by l.id desc",
                userId);
    }

    Map<String, Object> list(long id, int page, int size, long userId) {
        requireOwner(id, userId);
        // size=0 is the print view. Keep marked entries accessible in normal pages.
        if (size == 0) {
            var rows = db.queryForList("select * from entries where lid=? and simple=false order by id", id);
            return Map.of("total", rows.size(), "page", 1, "size", Math.max(rows.size(), 1),
                    "pages", 1, "items", rows);
        }
        int total = db.queryForObject("select count(*) from entries where lid=?", Integer.class, id);
        int pageSize = size <= 0 ? Math.max(total, 1) : Math.min(size, 1000);
        int pages = Math.max(1, (total + pageSize - 1) / pageSize);
        int currentPage = Math.max(1, Math.min(page, pages));
        var items = size <= 0 ? db.queryForList("select * from entries where lid=? order by id", id)
                : db.queryForList("select * from entries where lid=? order by id limit ? offset ?", id,
                        pageSize, (currentPage - 1) * pageSize);
        return Map.of("total", total, "page", currentPage, "size", pageSize, "pages", pages, "items",
                items);
    }

    void rename(long id, Map<String, String> m, long userId) {
        requireOwner(id, userId);
        db.update("update lists set name=? where id=?", field(m, "name", 100), id);
    }

    void delete(long id, long userId) {
        requireOwner(id, userId);
        db.update("delete from lists where id=?", id);
    }

    void remove(long id, long entry, long userId) {
        requireOwner(id, userId);
        db.update("delete from entries where lid=? and id=?", id, entry);
    }

    void setSimple(long id, long entry, boolean simple, long userId) {
        requireOwner(id, userId);
        if (db.update("update entries set simple=? where lid=? and id=?", simple, id, entry) == 0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "词条不存在");
    }

    void edit(long id, long entry, WordItem e, long userId) {
        requireOwner(id, userId);
        String word = clean(e.word(), 120);
        if (word.isEmpty())
            throw bad("请输入单词");
        db.update(
                "update entries set word=?,ipa=?,meaning=?,exchange=?,source='手动录入' where id=? and lid=?",
                word, clean(e.ipa(), 2000), clean(e.meaning(), 50000), clean(e.exchange(), 2000), entry,
                id);
    }

    Map<String, Object> search(String q, long userId) {
        long total = db.queryForObject(
                "select count(*) from entries e join lists l on e.lid=l.id where l.uid=? and locate(lower(?),lower(e.word))>0",
                Long.class, userId, q);
        var items = db.queryForList(
                "select e.*,l.name from entries e join lists l on e.lid=l.id where l.uid=? and locate(lower(?),lower(e.word))>0 order by e.word,l.id limit 300",
                userId, q);
        return Map.of("total", total, "shown", items.size(), "items", items);
    }

    record Batch(Long listId, String name, List<WordItem> items) {
    }

    @Transactional
    public Map<String, Object> save(Batch batch, long userId) {
        db.queryForObject("select id from account where id=? for update", Long.class, userId);
        if (batch.items() == null || batch.items().size() > 1000)
            throw bad("每批最多 1000 条");
        long id = resolveList(batch, userId);
        return insertEntries(id, batch.items());
    }

    private long resolveList(Batch batch, long userId) {
        long id;
        if (batch.listId() == null) {
            String name = clean(batch.name(), 100);
            if (name.isEmpty())
                throw bad("请输入词表名");
            db.update(
                    "insert into lists(uid,name) select ?,? where not exists(select 1 from lists where uid=? and name=?)",
                    userId, name, userId, name);
            id = db.queryForObject("select id from lists where uid=? and name=?", Long.class, userId,
                    name);
        } else {
            id = batch.listId();
            requireOwner(id, userId);
        }
        return id;
    }

    private Map<String, Object> insertEntries(long id, List<WordItem> items) {
        int added = 0, pending = 0, skipped = 0, duplicates = 0;
        var seen = new HashSet<String>();
        for (WordItem e : items) {
            String word = clean(e.word(), 120), meaning = clean(e.meaning(), 50000);
            if (word.isBlank()) {
                skipped++;
                continue;
            }
            if (!seen.add(word)) {
                duplicates++;
                continue;
            }
            int n = db.update(
                    "insert into entries(lid,word,ipa,meaning,source,exchange) select ?,?,?,?,?,? where not exists(select 1 from entries where lid=? and word=?)",
                    id, word, clean(e.ipa(), 2000), meaning, clean(e.source(), 200),
                    clean(e.exchange(), 2000), id, word);
            if (n > 0) {
                added++;
                if (meaning.isEmpty())
                    pending++;
            } else
                duplicates++;
        }
        return Map.of("id", id, "added", added, "duplicates", duplicates, "pending", pending, "skipped",
                skipped);
    }
}
