package app.words;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static app.words.Input.bad;

/**
 * 单词本跨账号导入导出：导出只包含词表名与学习内容，不携带账号身份或内部 ID；
 * 导入由服务端重新校验整个文件，不信任前端预览结果，任何写入都在单个事务内完成。
 */
@Service
class ListTransferService {
    static final String FORMAT = "wordsapp-notebook";
    static final int VERSION = 1;
    static final int MAX_LISTS = 100;
    static final int MAX_ENTRIES_PER_LIST = 5000;
    static final int MAX_TOTAL_ENTRIES = 20000;
    static final int MAX_EXPORT_IDS = 100;
    static final int MAX_FILE_BYTES = 5 * 1024 * 1024;
    /** 导入预览中每个词表展示的有效单词数量上限 */
    static final int PREVIEW_SAMPLES = 5;
    private static final int MAX_WORD = 120, MAX_IPA = 2000, MAX_MEANING = 50000, MAX_EXCHANGE = 2000,
            MAX_SOURCE = 200, MAX_NAME = 100;

    private final JdbcTemplate db;
    private final ObjectMapper json;

    ListTransferService(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    // ---------- 导出 ----------

    Map<String, Object> export(String idsParam, long userId) {
        List<Long> ids = parseIds(idsParam);
        LinkedHashMap<Long, String> own = new LinkedHashMap<>();
        db.query("select id,name from lists where uid=? order by id", rs -> {
            own.put(rs.getLong("id"), rs.getString("name"));
        }, userId);
        if (ids == null) {
            if (own.isEmpty())
                throw bad("还没有可导出的词表");
            if (own.size() > MAX_LISTS)
                throw bad("词表超过 " + MAX_LISTS + " 个，请分批勾选导出");
        } else {
            // 统一返回 404，不泄露别人的词表 id 是否存在
            for (Long id : ids)
                if (!own.containsKey(id))
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "词表不存在");
        }
        List<Long> order = ids == null ? new ArrayList<>(own.keySet()) : ids;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("format", FORMAT);
        out.put("version", VERSION);
        List<Map<String, Object>> lists = new ArrayList<>();
        for (Long id : order) {
            Map<String, Object> list = new LinkedHashMap<>();
            list.put("name", own.get(id));
            list.put("entries", db.query(
                    "select word,ipa,meaning,exchange,source,simple from entries where lid=? order by id",
                    (rs, i) -> {
                        Map<String, Object> entry = new LinkedHashMap<>();
                        entry.put("word", rs.getString("word"));
                        entry.put("ipa", nz(rs.getString("ipa")));
                        entry.put("meaning", nz(rs.getString("meaning")));
                        entry.put("exchange", nz(rs.getString("exchange")));
                        entry.put("source", nz(rs.getString("source")));
                        entry.put("simple", rs.getBoolean("simple"));
                        return entry;
                    }, id));
            lists.add(list);
        }
        out.put("lists", lists);
        return out;
    }

    String exportFilename() {
        return "wordsapp-notebooks-"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".json";
    }

    byte[] toJsonBytes(Map<String, Object> data) {
        try {
            return json.writerWithDefaultPrettyPrinter().writeValueAsBytes(data);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "导出失败，请重试");
        }
    }

    private List<Long> parseIds(String raw) {
        if (raw == null)
            return null;
        if (raw.isBlank())
            throw bad("词表 ID 不能为空");
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        for (String part : raw.split(",", -1)) {
            String s = part.strip();
            long id;
            try {
                id = Long.parseLong(s);
            } catch (NumberFormatException e) {
                throw bad("词表 ID 无效");
            }
            if (id <= 0)
                throw bad("词表 ID 无效");
            ids.add(id);
        }
        if (ids.size() > MAX_EXPORT_IDS)
            throw bad("一次最多导出 " + MAX_EXPORT_IDS + " 个词表");
        return new ArrayList<>(ids);
    }

    // ---------- 预览 ----------

    Map<String, Object> preview(String raw, long userId) {
        NormalizedFile file = normalizeFile(parseJson(raw));
        Set<String> reserved = new HashSet<>();
        db.query("select name from lists where uid=?", rs -> {
            reserved.add(rs.getString("name"));
        }, userId);
        List<Map<String, Object>> listViews = new ArrayList<>();
        int totalSimple = 0;
        for (NormalizedList list : file.lists()) {
            Set<String> fileWords = new LinkedHashSet<>();
            List<Map<String, Object>> samples = new ArrayList<>();
            int simple = 0;
            for (NormalizedEntry e : list.entries()) {
                fileWords.add(e.word());
                if (e.simple())
                    simple++;
                if (samples.size() < PREVIEW_SAMPLES) {
                    Map<String, Object> sample = new LinkedHashMap<>();
                    sample.put("word", e.word());
                    sample.put("meaning", e.meaning());
                    samples.add(sample);
                }
            }
            int fileDuplicate = list.entries().size() - fileWords.size();
            List<Long> sameIds = db.queryForList("select id from lists where uid=? and name=?", Long.class,
                    userId, list.name());
            Long sameId = sameIds.isEmpty() ? null : sameIds.get(0);
            int sameDuplicate = 0;
            int existingCount = 0;
            if (sameId != null) {
                existingCount = db.queryForObject("select count(*) from entries where lid=?", Integer.class,
                        sameId);
                Set<String> existing = new HashSet<>(
                        db.queryForList("select word from entries where lid=?", String.class, sameId));
                for (String word : fileWords)
                    if (existing.contains(word))
                        sameDuplicate++;
            }
            String suggested = uniqueName(list.name(), reserved);
            reserved.add(suggested);
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("name", list.name());
            view.put("entries", list.entries().size() + list.failed());
            view.put("valid", list.entries().size());
            view.put("failed", list.failed());
            view.put("simple", simple);
            // 不向前端暴露任何内部词表 ID；只告知是否同名及现有词数
            view.put("exists", sameId != null);
            view.put("existingCount", existingCount);
            view.put("sameNameDuplicate", sameDuplicate);
            view.put("fileDuplicate", fileDuplicate);
            view.put("suggestedNewName", suggested);
            // 导入前展示前 5 个有效单词及中文释义（不足 5 个则全部返回）
            view.put("samples", samples);
            listViews.add(view);
            totalSimple += simple;
        }
        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("lists", file.lists().size());
        totals.put("entries", file.totalEntries());
        totals.put("valid", file.validEntries());
        totals.put("failed", file.failedEntries());
        totals.put("simple", totalSimple);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("format", FORMAT);
        out.put("version", VERSION);
        out.put("lists", listViews);
        out.put("totals", totals);
        return out;
    }

    // ---------- 导入 ----------

    @Transactional
    public Map<String, Object> importFile(String raw, long userId) {
        JsonNode body = parseJson(raw);
        if (!body.isObject())
            throw bad("请求格式错误：顶层必须是 JSON 对象");
        JsonNode fileNode = body.get("file");
        if (fileNode == null || !fileNode.isObject())
            throw bad("请求缺少导入文件");
        try {
            // 包装体上限 6 MB，但嵌入的 file 本身仍不得超过 5 MB
            if (json.writeValueAsBytes(fileNode).length > MAX_FILE_BYTES)
                throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "导入文件不能超过 5 MB");
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw bad("请求缺少导入文件");
        }
        NormalizedFile file = normalizeFile(fileNode);
        Map<Integer, Target> targets = parseTargets(body.get("targets"), file.lists().size());

        // 写入前先锁住当前账号，串行化同一账号的导入，避免并发重复写入
        db.queryForObject("select id from account where id=? for update", Long.class, userId);

        LinkedHashMap<String, Long> nameToId = new LinkedHashMap<>();
        db.query("select id,name from lists where uid=? order by id", rs -> {
            nameToId.put(rs.getString("name"), rs.getLong("id"));
        }, userId);
        Set<String> taken = new HashSet<>(nameToId.keySet());

        // 先完成全部目标的决策与重名校验，再开始写库；任何错误都不会留下半截数据
        List<Planned> plan = new ArrayList<>();
        for (int i = 0; i < file.lists().size(); i++) {
            NormalizedList list = file.lists().get(i);
            Target target = targets.get(i);
            String mode = target == null
                    ? (nameToId.containsKey(list.name()) ? "merge" : "new")
                    : target.mode();
            if ("merge".equals(mode)) {
                Long existing = nameToId.get(list.name());
                if (existing != null) {
                    plan.add(new Planned(list, "merged", existing, list.name()));
                } else {
                    // 合并目标不存在时按原名称新建，并占用该名称避免本次事务内重名
                    taken.add(list.name());
                    plan.add(new Planned(list, "created", null, list.name()));
                }
            } else {
                String wanted = target != null && target.name() != null ? target.name() : null;
                String newName;
                if (wanted != null) {
                    if (taken.contains(wanted))
                        throw bad("你已经有一个同名的词表了：" + wanted);
                    newName = wanted;
                } else {
                    newName = uniqueName(list.name(), taken);
                }
                taken.add(newName);
                plan.add(new Planned(list, "created", null, newName));
            }
        }

        List<Map<String, Object>> results = new ArrayList<>();
        int totalAdded = 0, totalDuplicates = 0, totalFailed = 0;
        for (Planned p : plan) {
            int added = 0, duplicates = 0, simpleAdded = 0;
            String action;
            Long listId = null;
            if (p.list().entries().isEmpty() && p.list().failed() > 0) {
                // 这个词表所有词条都格式无效：不创建空词表，也不改动已有词表
                action = "skipped";
            } else if (p.existingId() != null) {
                action = "merged";
                listId = p.existingId();
                int[] counts = insertEntries(listId, p.list().entries());
                added = counts[0];
                duplicates = counts[1];
                simpleAdded = counts[2];
            } else {
                action = "created";
                String newName = p.newName();
                db.update("insert into lists(uid,name) values(?,?)", userId, newName);
                listId = db.queryForObject("select id from lists where uid=? and name=?", Long.class, userId,
                        newName);
                int[] counts = insertEntries(listId, p.list().entries());
                added = counts[0];
                duplicates = counts[1];
                simpleAdded = counts[2];
            }
            int failed = p.list().failed();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", "created".equals(action) ? p.newName() : p.list().name());
            row.put("action", action);
            row.put("listId", listId);
            row.put("added", added);
            row.put("duplicates", duplicates);
            row.put("failed", failed);
            row.put("simple", simpleAdded);
            results.add(row);
            totalAdded += added;
            totalDuplicates += duplicates;
            totalFailed += failed;
        }

        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("lists", results.size());
        totals.put("added", totalAdded);
        totals.put("duplicates", totalDuplicates);
        totals.put("failed", totalFailed);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("lists", results);
        out.put("totals", totals);
        return out;
    }

    /** 返回 {新增, 重复跳过, 新增中标记为简单的数量}。重复单词默认跳过，不覆盖已有词条。 */
    private int[] insertEntries(long listId, List<NormalizedEntry> entries) {
        int added = 0, duplicates = 0, simpleAdded = 0;
        Set<String> seen = new HashSet<>();
        for (NormalizedEntry e : entries) {
            if (!seen.add(e.word())) {
                duplicates++;
                continue;
            }
            int n = db.update(
                    "insert into entries(lid,word,ipa,meaning,source,exchange,simple) select ?,?,?,?,?,?,? where not exists(select 1 from entries where lid=? and word=?)",
                    listId, e.word(), e.ipa(), e.meaning(), e.source(), e.exchange(), e.simple(), listId,
                    e.word());
            if (n > 0) {
                added++;
                if (e.simple())
                    simpleAdded++;
            } else {
                duplicates++;
            }
        }
        return new int[] {added, duplicates, simpleAdded};
    }

    private Map<Integer, Target> parseTargets(JsonNode arr, int listCount) {
        Map<Integer, Target> map = new LinkedHashMap<>();
        if (arr == null || arr.isNull())
            return map;
        if (!arr.isArray())
            throw bad("请求格式错误：targets 必须是数组");
        if (arr.size() > listCount)
            throw bad("请求格式错误：targets 数量超出文件词表数");
        for (JsonNode t : arr) {
            if (t == null || !t.isObject())
                throw bad("请求格式错误：targets 元素必须是对象");
            JsonNode idx = t.get("index");
            if (idx == null || !idx.isIntegralNumber() || !idx.canConvertToInt())
                throw bad("请求格式错误：targets.index 必须是整数");
            int index = idx.intValue();
            if (index < 0 || index >= listCount)
                throw bad("请求格式错误：targets.index 超出范围");
            if (map.containsKey(index))
                throw bad("请求格式错误：targets.index 重复");
            String mode = "merge";
            JsonNode mn = t.get("mode");
            if (mn != null && !mn.isNull()) {
                if (!mn.isTextual()
                        || !(mn.textValue().equals("merge") || mn.textValue().equals("new")))
                    throw bad("请求格式错误：targets.mode 仅支持 merge 或 new");
                mode = mn.textValue();
            }
            String name = null;
            JsonNode nn = t.get("name");
            if (nn != null && !nn.isNull()) {
                if (!nn.isTextual())
                    throw bad("请求格式错误：词表名称必须是字符串");
                name = nn.textValue().strip();
                if (name.isEmpty() || name.length() > MAX_NAME)
                    throw bad("请检查词表名称（1 到 100 个字符）");
            }
            if ("merge".equals(mode))
                name = null;
            map.put(index, new Target(mode, name));
        }
        return map;
    }

    // ---------- 文件解析与校验 ----------

    private JsonNode parseJson(String raw) {
        if (raw == null || raw.isBlank())
            throw bad("文件内容为空");
        JsonNode root;
        try {
            root = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).readTree(raw);
        } catch (Exception e) {
            throw bad("文件不是有效的 JSON");
        }
        if (root == null || root.isMissingNode() || root.isNull())
            throw bad("文件不是有效的 JSON");
        return root;
    }

    private NormalizedFile normalizeFile(JsonNode root) {
        if (!root.isObject())
            throw bad("文件格式错误：顶层必须是 JSON 对象");
        JsonNode fmt = root.get("format");
        if (fmt == null || !fmt.isTextual() || !FORMAT.equals(fmt.textValue()))
            throw bad("文件格式错误：不是词笺导出的词表文件");
        JsonNode ver = root.get("version");
        if (ver == null || !ver.isIntegralNumber() || !ver.canConvertToInt() || ver.intValue() != VERSION)
            throw bad("文件版本不支持，仅支持版本 " + VERSION);
        JsonNode listsNode = root.get("lists");
        if (listsNode == null || !listsNode.isArray())
            throw bad("文件格式错误：lists 必须是数组");
        int listCount = listsNode.size();
        if (listCount == 0)
            throw bad("文件里没有可导入的词表");
        if (listCount > MAX_LISTS)
            throw bad("文件最多包含 " + MAX_LISTS + " 个词表");
        int total = 0, valid = 0, failed = 0;
        Set<String> names = new HashSet<>();
        List<NormalizedList> lists = new ArrayList<>();
        for (int li = 0; li < listCount; li++) {
            JsonNode ln = listsNode.get(li);
            if (ln == null || !ln.isObject())
                throw bad("文件格式错误：第 " + (li + 1) + " 个词表不是对象");
            JsonNode nameNode = ln.get("name");
            if (nameNode == null || !nameNode.isTextual())
                throw bad("文件格式错误：第 " + (li + 1) + " 个词表缺少名称");
            String name = nameNode.textValue().strip();
            if (name.isEmpty())
                throw bad("文件格式错误：第 " + (li + 1) + " 个词表名称为空");
            if (name.length() > MAX_NAME)
                throw bad("文件格式错误：第 " + (li + 1) + " 个词表名称过长");
            if (!names.add(name))
                throw bad("文件里有同名词表：" + name);
            JsonNode entriesNode = ln.get("entries");
            if (entriesNode == null || !entriesNode.isArray())
                throw bad("文件格式错误：词表「" + name + "」的 entries 必须是数组");
            if (entriesNode.size() > MAX_ENTRIES_PER_LIST)
                throw bad("单个词表最多导入 " + MAX_ENTRIES_PER_LIST + " 条");
            if ((long) total + entriesNode.size() > MAX_TOTAL_ENTRIES)
                throw bad("文件最多导入 " + MAX_TOTAL_ENTRIES + " 条词条");
            total += entriesNode.size();
            List<NormalizedEntry> entries = new ArrayList<>();
            int listFailed = 0;
            for (JsonNode en : entriesNode) {
                NormalizedEntry parsed = parseEntry(en);
                if (parsed == null) {
                    listFailed++;
                    continue;
                }
                entries.add(parsed);
            }
            valid += entries.size();
            failed += listFailed;
            lists.add(new NormalizedList(name, entries, listFailed));
        }
        if (valid == 0 && failed > 0)
            throw bad("文件里没有可导入的有效单词");
        return new NormalizedFile(lists, total, valid, failed);
    }

    private NormalizedEntry parseEntry(JsonNode n) {
        if (n == null || !n.isObject())
            return null;
        String word = optionalString(n.get("word"), MAX_WORD, true);
        if (word == null)
            return null;
        String ipa = optionalString(n.get("ipa"), MAX_IPA, false);
        if (ipa == null)
            return null;
        String meaning = optionalString(n.get("meaning"), MAX_MEANING, false);
        if (meaning == null)
            return null;
        String exchange = optionalString(n.get("exchange"), MAX_EXCHANGE, false);
        if (exchange == null)
            return null;
        // 缺失的文本字段一律归一化为空串，来源缺失时标记为「文件导入」
        String source = n.hasNonNull("source") ? optionalString(n.get("source"), MAX_SOURCE, false)
                : "文件导入";
        if (source == null)
            return null;
        boolean simple = false;
        JsonNode sn = n.get("simple");
        if (sn != null && !sn.isNull()) {
            if (!sn.isBoolean())
                return null;
            simple = sn.booleanValue();
        }
        return new NormalizedEntry(word, ipa, meaning, exchange, source, simple);
    }

    private String optionalString(JsonNode n, int max, boolean required) {
        if (n == null || n.isNull())
            return required ? null : "";
        if (!n.isTextual())
            return null;
        String s = n.textValue();
        if (s.length() > max)
            return null;
        s = s.strip();
        if (required && s.isEmpty())
            return null;
        return s;
    }

    private String uniqueName(String base, Set<String> taken) {
        String b = base.length() > MAX_NAME ? base.substring(0, MAX_NAME) : base;
        if (!taken.contains(b))
            return b;
        for (int n = 2; n < 10000; n++) {
            String suffix = "（" + n + "）";
            int keep = Math.min(b.length(), MAX_NAME - suffix.length());
            String candidate = b.substring(0, keep).stripTrailing() + suffix;
            if (!taken.contains(candidate))
                return candidate;
        }
        throw bad("词表名称冲突太多，请手动指定名称");
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private record NormalizedEntry(String word, String ipa, String meaning, String exchange, String source,
            boolean simple) {
    }

    private record NormalizedList(String name, List<NormalizedEntry> entries, int failed) {
    }

    private record NormalizedFile(List<NormalizedList> lists, int totalEntries, int validEntries,
            int failedEntries) {
    }

    private record Target(String mode, String name) {
    }

    private record Planned(NormalizedList list, String action, Long existingId, String newName) {
    }
}
