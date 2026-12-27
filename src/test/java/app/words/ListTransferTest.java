package app.words;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:transferTest;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class ListTransferTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate db;
    @Autowired
    PasswordHasher passwords;
    @Autowired
    ObjectMapper mapper;

    private String email(String tag) {
        return tag + "-" + UUID.randomUUID() + "@example.com";
    }

    private MockHttpSession login(String email) throws Exception {
        db.update("insert into account(email,hash,verified,enabled,admin) values(?,?,true,true,false)",
                email, passwords.newHash("password123"));
        return (MockHttpSession) mvc
                .perform(post("/api/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"password123\"}"))
                .andExpect(status().isOk()).andReturn().getRequest().getSession();
    }

    private long createList(MockHttpSession session, String name, List<Object[]> entries) throws Exception {
        ArrayNode items = mapper.createArrayNode();
        for (Object[] e : entries) {
            ObjectNode item = items.addObject();
            item.put("word", (String) e[0]);
            item.put("ipa", (String) e[1]);
            item.put("meaning", (String) e[2]);
            item.put("source", (String) e[3]);
            item.put("exchange", (String) e[4]);
            if (e.length > 5)
                item.put("simple", (Boolean) e[5]);
        }
        ObjectNode body = mapper.createObjectNode();
        body.put("name", name);
        body.set("items", items);
        MvcResult r = mvc.perform(post("/api/import").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(body.toString())).andExpect(status().isOk())
                .andReturn();
        return mapper.readTree(r.getResponse().getContentAsByteArray()).get("id").asLong();
    }

    private MvcResult export(MockHttpSession session, String ids) throws Exception {
        var req = get("/api/lists/export").session(session);
        if (ids != null)
            req = req.param("ids", ids);
        return mvc.perform(req).andExpect(status().isOk()).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return mapper.readTree(r.getResponse().getContentAsByteArray());
    }

    private JsonNode entry(MockHttpSession session, long listId, String word) throws Exception {
        // size=0 是打印视图，会排除简单词；这里用普通列表读取全部词条
        MvcResult r = mvc.perform(get("/api/lists/{id}", listId).session(session).param("size", "100"))
                .andExpect(status().isOk()).andReturn();
        for (JsonNode item : json(r).get("items"))
            if (word.equals(item.get("WORD").asText()))
                return item;
        return null;
    }

    private ObjectNode fileWithList(String name, ObjectNode... entries) {
        ObjectNode file = mapper.createObjectNode();
        file.put("format", "wordsapp-notebook");
        file.put("version", 1);
        ArrayNode lists = file.putArray("lists");
        ObjectNode list = lists.addObject();
        list.put("name", name);
        ArrayNode arr = list.putArray("entries");
        for (ObjectNode e : entries)
            arr.add(e);
        return file;
    }

    private ObjectNode entryNode(String word) {
        ObjectNode e = mapper.createObjectNode();
        e.put("word", word);
        e.put("ipa", "");
        e.put("meaning", "");
        e.put("exchange", "");
        e.put("source", "");
        e.put("simple", false);
        return e;
    }

    @Test
    void exportSingleMultipleAndAllPreservesDataWithoutPrivacy() throws Exception {
        MockHttpSession a = login(email("alice"));
        long first = createList(a, "阅读第一单元",
                List.<Object[]>of(new Object[] {"adapt", "/əˈdæpt/", "v. 适应；调整", "手动录入",
                        "d:adapted/i:adapting/p:adapted/3:adapts", true}));
        long empty = createList(a, "空词表", List.of());
        // 标记简单词通过真实接口写入，确保导出的是数据库里的状态
        JsonNode adapt = entry(a, first, "adapt");
        mvc.perform(put("/api/lists/{id}/entries/{entry}/simple", first, adapt.get("ID").asLong()).session(a)
                .contentType(MediaType.APPLICATION_JSON).content("{\"simple\":true}"))
                .andExpect(status().isOk());

        // 单个导出
        MvcResult one = export(a, String.valueOf(first));
        assertEquals("application/json;charset=UTF-8",
                one.getResponse().getContentType());
        assertTrue(one.getResponse().getHeader("Content-Disposition")
                .startsWith("attachment; filename=\"wordsapp-notebooks-"));
        assertEquals("no-store", one.getResponse().getHeader("Cache-Control"));
        assertEquals("nosniff", one.getResponse().getHeader("X-Content-Type-Options"));
        String rawOne = new String(one.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        JsonNode oneJson = mapper.readTree(rawOne);
        assertEquals("wordsapp-notebook", oneJson.get("format").asText());
        assertEquals(1, oneJson.get("version").asInt());
        assertEquals(1, oneJson.get("lists").size());
        JsonNode list = oneJson.at("/lists/0");
        assertEquals("阅读第一单元", list.get("name").asText());
        assertEquals(1, list.get("entries").size());
        JsonNode ex = list.at("/entries/0");
        assertEquals("adapt", ex.get("word").asText());
        assertEquals("/əˈdæpt/", ex.get("ipa").asText());
        assertEquals("v. 适应；调整", ex.get("meaning").asText());
        assertEquals("手动录入", ex.get("source").asText());
        assertEquals("d:adapted/i:adapting/p:adapted/3:adapts", ex.get("exchange").asText());
        assertTrue(ex.get("simple").asBoolean());
        // 导出文件不包含账号隐私与内部标识
        assertFalse(rawOne.contains("alice-"));
        assertFalse(rawOne.contains("@example.com"));
        assertFalse(rawOne.toLowerCase().contains("email"));
        assertFalse(rawOne.contains("\"uid\""));
        assertFalse(rawOne.contains("\"ID\""));
        assertFalse(rawOne.contains("\"LID\""));
        assertFalse(rawOne.contains("\"id\""));

        // 多个导出（顺序按传入）
        MvcResult many = export(a, empty + "," + first);
        JsonNode manyJson = json(many);
        assertEquals(2, manyJson.get("lists").size());
        assertEquals("空词表", manyJson.at("/lists/0/name").asText());
        assertEquals(0, manyJson.at("/lists/0/entries").size());
        assertEquals("阅读第一单元", manyJson.at("/lists/1/name").asText());

        // 全部导出
        JsonNode all = json(export(a, null));
        assertEquals(2, all.get("lists").size());

        // 账号 B 导入：完整保留字段
        MockHttpSession b = login(email("bob"));
        MvcResult preview = mvc.perform(post("/api/lists/import/preview").session(b)
                .contentType(MediaType.APPLICATION_JSON).content(oneJson.toString()))
                .andExpect(status().isOk()).andReturn();
        JsonNode pv = json(preview);
        assertEquals("阅读第一单元", pv.at("/lists/0/name").asText());
        assertEquals(1, pv.at("/lists/0/entries").asInt());
        assertEquals(1, pv.at("/lists/0/valid").asInt());
        assertEquals(0, pv.at("/lists/0/failed").asInt());
        assertEquals(1, pv.at("/lists/0/simple").asInt());
        assertFalse(pv.at("/lists/0/exists").asBoolean());
        assertEquals(0, pv.at("/lists/0/existingCount").asInt());
        assertFalse(pv.at("/lists/0").has("sameNameListId"));
        assertFalse(pv.at("/lists/0").has("listId"));
        assertEquals("阅读第一单元", pv.at("/lists/0/suggestedNewName").asText());
        assertEquals(1, pv.at("/totals/lists").asInt());
        assertEquals(1, pv.at("/totals/valid").asInt());

        ObjectNode req = mapper.createObjectNode();
        req.set("file", oneJson);
        MvcResult imported = mvc.perform(post("/api/lists/import").session(b)
                .contentType(MediaType.APPLICATION_JSON).content(req.toString())).andExpect(status().isOk())
                .andReturn();
        JsonNode res = json(imported);
        assertEquals("created", res.at("/lists/0/action").asText());
        assertEquals(1, res.at("/lists/0/added").asInt());
        assertEquals(0, res.at("/lists/0/duplicates").asInt());
        assertEquals(1, res.at("/lists/0/simple").asInt());
        assertEquals(1, res.at("/totals/added").asInt());
        long newId = res.at("/lists/0/listId").asLong();
        JsonNode copied = entry(b, newId, "adapt");
        assertNotNull(copied);
        assertEquals("/əˈdæpt/", copied.get("IPA").asText());
        assertEquals("v. 适应；调整", copied.get("MEANING").asText());
        assertEquals("d:adapted/i:adapting/p:adapted/3:adapts", copied.get("EXCHANGE").asText());
        assertEquals("手动录入", copied.get("SOURCE").asText());
        assertTrue(copied.get("SIMPLE").asBoolean());

        // B 导入全部（含空词表）：同名默认合并、重复跳过，空词表新建；不影响 A
        ObjectNode allReq = mapper.createObjectNode();
        allReq.set("file", all);
        mvc.perform(post("/api/lists/import").session(b).contentType(MediaType.APPLICATION_JSON)
                .content(allReq.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.added").value(0))
                .andExpect(jsonPath("$.totals.duplicates").value(1));
        MvcResult bLists = mvc.perform(get("/api/lists").session(b)).andExpect(status().isOk()).andReturn();
        assertEquals(2, json(bLists).size()); // 阅读第一单元（合并）+ 空词表（新建）
        MvcResult aLists = mvc.perform(get("/api/lists").session(a)).andExpect(status().isOk()).andReturn();
        assertEquals(2, json(aLists).size());
    }

    @Test
    void exportRequiresLoginAndOwnership() throws Exception {
        MockHttpSession a = login(email("owner"));
        long listA = createList(a, "A的词表", List.<Object[]>of(new Object[] {"one", "", "一", "", ""}));
        MockHttpSession b = login(email("other"));
        mvc.perform(get("/api/lists/export")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("请先登录"));
        mvc.perform(post("/api/lists/import/preview").contentType(MediaType.APPLICATION_JSON)
                .content(fileWithList("x", entryNode("a")).toString()))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/lists/import").contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isUnauthorized());
        // 别人的词表 id 统一 404，不泄露存在性
        mvc.perform(get("/api/lists/export").session(b).param("ids", String.valueOf(listA)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value("词表不存在"));
        mvc.perform(get("/api/lists/export").session(b).param("ids", "999999"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value("词表不存在"));
        mvc.perform(get("/api/lists/export").session(b)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("还没有可导出的词表"));
        mvc.perform(get("/api/lists/export").session(a).param("ids", "abc")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("词表 ID 无效"));
        mvc.perform(get("/api/lists/export").session(a).param("ids", "0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/lists/export").session(a).param("ids", "-5")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/lists/export").session(a).param("ids", "")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("词表 ID 不能为空"));
        mvc.perform(get("/api/lists/export").session(a).param("ids", "1,,2"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("词表 ID 无效"));
        // 被停用账号的旧会话立即失效
        String disabledEmail = email("disabled");
        MockHttpSession disabled = login(disabledEmail);
        db.update("update account set enabled=false where email=?", disabledEmail);
        mvc.perform(get("/api/lists/export").session(disabled)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("请先登录"));
    }

    @Test
    void mergeSkipsDuplicatesAndKeepsExistingDataAndSaveAsCreatesNewList() throws Exception {
        MockHttpSession a = login(email("source"));
        long aList = createList(a, "核心词",
                List.<Object[]>of(new Object[] {"adapt", "/əˈdæpt/", "A 的释义", "手动录入", "d:adapted", true},
                        new Object[] {"harbor", "/ˈhɑːrbər/", "港口", "ECDICT", "s:harbors", false}));
        mvc.perform(put("/api/lists/{id}/entries/{entry}/simple", aList, entry(a, aList, "adapt").get("ID").asLong())
                .session(a).contentType(MediaType.APPLICATION_JSON).content("{\"simple\":true}"))
                .andExpect(status().isOk());
        JsonNode exported = json(export(a, String.valueOf(aList)));

        MockHttpSession b = login(email("target"));
        long bList = createList(b, "核心词", List.<Object[]>of(new Object[] {"adapt", "", "B 原有释义", "手动录入", ""}));

        // 预览：同名词表 + 重复数，不写库
        MvcResult pvRes = mvc.perform(post("/api/lists/import/preview").session(b)
                .contentType(MediaType.APPLICATION_JSON).content(exported.toString()))
                .andExpect(status().isOk()).andReturn();
        JsonNode pv = json(pvRes);
        assertTrue(pv.at("/lists/0/exists").asBoolean());
        assertEquals(1, pv.at("/lists/0/existingCount").asInt());
        assertEquals(1, pv.at("/lists/0/sameNameDuplicate").asInt());
        assertEquals(0, pv.at("/lists/0/fileDuplicate").asInt());
        assertEquals("核心词（2）", pv.at("/lists/0/suggestedNewName").asText());
        assertFalse(pv.at("/lists/0").has("sameNameListId"));
        assertFalse(pv.at("/lists/0").has("listId"));
        mvc.perform(get("/api/lists").session(b)).andExpect(jsonPath("$.length()").value(1));

        // 合并：重复 adapt 跳过且不覆盖原释义，harbor 新增并保留全部字段
        ObjectNode mergeReq = mapper.createObjectNode();
        mergeReq.set("file", exported);
        ObjectNode target = mergeReq.putArray("targets").addObject();
        target.put("index", 0);
        target.put("mode", "merge");
        JsonNode merged = json(mvc.perform(post("/api/lists/import").session(b)
                .contentType(MediaType.APPLICATION_JSON).content(mergeReq.toString()))
                .andExpect(status().isOk()).andReturn());
        assertEquals("merged", merged.at("/lists/0/action").asText());
        assertEquals(bList, merged.at("/lists/0/listId").asLong());
        assertEquals(1, merged.at("/lists/0/added").asInt());
        assertEquals(1, merged.at("/lists/0/duplicates").asInt());
        assertEquals(0, merged.at("/lists/0/failed").asInt());
        JsonNode adapt = entry(b, bList, "adapt");
        assertEquals("B 原有释义", adapt.get("MEANING").asText());
        assertFalse(adapt.get("SIMPLE").asBoolean());
        JsonNode harbor = entry(b, bList, "harbor");
        assertEquals("/ˈhɑːrbər/", harbor.get("IPA").asText());
        assertEquals("港口", harbor.get("MEANING").asText());
        assertEquals("s:harbors", harbor.get("EXCHANGE").asText());

        // 另存（不指定名字）：自动生成唯一名称
        ObjectNode saveAsReq = mapper.createObjectNode();
        saveAsReq.set("file", exported);
        ArrayNode targets = saveAsReq.putArray("targets");
        targets.addObject().put("index", 0).put("mode", "new");
        JsonNode saved = json(mvc.perform(post("/api/lists/import").session(b)
                .contentType(MediaType.APPLICATION_JSON).content(saveAsReq.toString()))
                .andExpect(status().isOk()).andReturn());
        assertEquals("created", saved.at("/lists/0/action").asText());
        assertEquals("核心词（2）", saved.at("/lists/0/name").asText());
        assertEquals(2, saved.at("/lists/0/added").asInt());
        assertEquals(1, saved.at("/lists/0/simple").asInt());
        long copyId = saved.at("/lists/0/listId").asLong();
        assertNotNull(entry(b, copyId, "adapt"));
        assertTrue(entry(b, copyId, "adapt").get("SIMPLE").asBoolean());
        assertEquals("A 的释义", entry(b, copyId, "adapt").get("MEANING").asText());

        // 另存指定名称与已有词表重名：整单 400 且不留下第一个词表
        ObjectNode file = mapper.createObjectNode();
        file.put("format", "wordsapp-notebook");
        file.put("version", 1);
        ArrayNode lists = file.putArray("lists");
        ObjectNode l1 = lists.addObject();
        l1.put("name", "新词表一");
        l1.putArray("entries").add(entryNode("alpha"));
        ObjectNode l2 = lists.addObject();
        l2.put("name", "新词表二");
        l2.putArray("entries").add(entryNode("beta"));
        ObjectNode conflictReq = mapper.createObjectNode();
        conflictReq.set("file", file);
        ArrayNode conflictTargets = conflictReq.putArray("targets");
        conflictTargets.addObject().put("index", 0).put("mode", "new").put("name", "不该创建");
        conflictTargets.addObject().put("index", 1).put("mode", "new").put("name", "核心词");
        mvc.perform(post("/api/lists/import").session(b).contentType(MediaType.APPLICATION_JSON)
                .content(conflictReq.toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("你已经有一个同名的词表了：核心词"));
        mvc.perform(get("/api/lists").session(b)).andExpect(jsonPath("$.length()").value(2));

        // 目标参数校验
        ObjectNode badTargets = mapper.createObjectNode();
        badTargets.set("file", file);
        badTargets.putArray("targets").addObject().put("index", 5).put("mode", "new");
        mvc.perform(post("/api/lists/import").session(b).contentType(MediaType.APPLICATION_JSON)
                .content(badTargets.toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请求格式错误：targets.index 超出范围"));
        ObjectNode badMode = mapper.createObjectNode();
        badMode.set("file", file);
        badMode.putArray("targets").addObject().put("index", 0).put("mode", "copy");
        mvc.perform(post("/api/lists/import").session(b).contentType(MediaType.APPLICATION_JSON)
                .content(badMode.toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请求格式错误：targets.mode 仅支持 merge 或 new"));
        ObjectNode dupIndex = mapper.createObjectNode();
        dupIndex.set("file", file);
        dupIndex.putArray("targets").addObject().put("index", 0).put("mode", "new");
        dupIndex.withArray("targets").addObject().put("index", 0).put("mode", "new");
        mvc.perform(post("/api/lists/import").session(b).contentType(MediaType.APPLICATION_JSON)
                .content(dupIndex.toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请求格式错误：targets.index 重复"));
    }

    @Test
    void validationRejectsMalformedFilesAndSkipsInvalidEntries() throws Exception {
        MockHttpSession a = login(email("validation"));
        // 损坏 / 空文件
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content("")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("文件内容为空"));
        // 原有接口收到畸形 JSON 时也返回统一中文 message
        mvc.perform(post("/api/import").session(a).contentType(MediaType.APPLICATION_JSON).content("{bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请求内容不是有效的 JSON"));
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content("{broken")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("文件不是有效的 JSON"));
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content("{\"format\":\"wordsapp-notebook\",\"version\":1,\"lists\":[]} trailing"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("文件不是有效的 JSON"));
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content("{\"format\":\"wordsapp-notebook\",\"format\":\"wordsapp-notebook\",\"version\":1,\"lists\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("文件不是有效的 JSON"));
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content("[]")).andExpect(status().isBadRequest());
        // 格式 / 版本
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content("{\"format\":\"other\",\"version\":1,\"lists\":[]}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("文件格式错误：不是词笺导出的词表文件"));
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content("{\"format\":\"wordsapp-notebook\",\"version\":2,\"lists\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("文件版本不支持，仅支持版本 1"));
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content("{\"format\":\"wordsapp-notebook\",\"version\":\"1\",\"lists\":[]}"))
                .andExpect(status().isBadRequest());
        // 空词表列表
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content("{\"format\":\"wordsapp-notebook\",\"version\":1,\"lists\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("文件里没有可导入的词表"));
        // 词表名称非法 / entries 非数组 / 重名词表
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content("{\"format\":\"wordsapp-notebook\",\"version\":1,\"lists\":[{\"name\":\" \",\"entries\":[]}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("文件格式错误：第 1 个词表名称为空"));
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content("{\"format\":\"wordsapp-notebook\",\"version\":1,\"lists\":[{\"name\":\"x\",\"entries\":{}}]}"))
                .andExpect(status().isBadRequest());
        String dupNames = "{\"format\":\"wordsapp-notebook\",\"version\":1,\"lists\":["
                + "{\"name\":\"同名\",\"entries\":[{\"word\":\"a\"}]},{\"name\":\"同名\",\"entries\":[{\"word\":\"b\"}]}]}";
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content(dupNames)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("文件里有同名词表：同名"));
        // 词表内所有条目无效 -> 拒绝
        String allInvalid = "{\"format\":\"wordsapp-notebook\",\"version\":1,\"lists\":[{\"name\":\"x\",\"entries\":["
                + "{\"word\":\"\"},{\"word\":123},{\"ipa\":\"missing word\"}]}]}";
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content(allInvalid)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("文件里没有可导入的有效单词"));
        // 错误 Content-Type：415 + 明确中文 message
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.TEXT_PLAIN)
                .content("{\"format\":\"wordsapp-notebook\",\"version\":1,\"lists\":[]}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.message").value("请求内容类型不支持，请使用 application/json"));
        // UTF-8 BOM 兼容
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content("\uFEFF{\"format\":\"wordsapp-notebook\",\"version\":1,\"lists\":[{\"name\":\"BOM表\",\"entries\":[{\"word\":\"bom\"}]}]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lists[0].name").value("BOM表"));

        // 混合有效与无效条目：无效条目计入 failed，不影响有效条目
        ObjectNode file = fileWithList("混合词表", entryNode("valid1"));
        ArrayNode entries = (ArrayNode) file.at("/lists/0/entries");
        entries.addObject().put("word", "  "); // 空词
        entries.addObject().put("word", 123); // 非字符串
        ObjectNode tooLong = entries.addObject();
        tooLong.put("word", "longfield");
        tooLong.putArray("ipa"); // ipa 非字符串
        ObjectNode longMeaning = entries.addObject();
        longMeaning.put("word", "longmeaning");
        longMeaning.put("meaning", "x".repeat(50001));
        ObjectNode badSimple = entries.addObject();
        badSimple.put("word", "badsimple");
        badSimple.put("simple", "yes");
        entries.add("not-an-object");
        entries.addObject().put("word", "a".repeat(121));

        JsonNode pv = json(mvc.perform(post("/api/lists/import/preview").session(a)
                .contentType(MediaType.APPLICATION_JSON).content(file.toString()))
                .andExpect(status().isOk()).andReturn());
        assertEquals(8, pv.at("/lists/0/entries").asInt());
        assertEquals(1, pv.at("/lists/0/valid").asInt());
        assertEquals(7, pv.at("/lists/0/failed").asInt());
        assertEquals(1, pv.at("/totals/valid").asInt());
        assertEquals(7, pv.at("/totals/failed").asInt());

        ObjectNode req = mapper.createObjectNode();
        req.set("file", file);
        JsonNode res = json(mvc.perform(post("/api/lists/import").session(a)
                .contentType(MediaType.APPLICATION_JSON).content(req.toString()))
                .andExpect(status().isOk()).andReturn());
        assertEquals(1, res.at("/lists/0/added").asInt());
        assertEquals(0, res.at("/lists/0/duplicates").asInt());
        assertEquals(7, res.at("/lists/0/failed").asInt());
        assertEquals("混合词表", res.at("/lists/0/name").asText());

        // 文件内重复单词：后出现的计入 duplicates
        ObjectNode dupFile = fileWithList("文件内重复", entryNode("same"), entryNode("same"));
        ObjectNode dupReq = mapper.createObjectNode();
        dupReq.set("file", dupFile);
        JsonNode dupRes = json(mvc.perform(post("/api/lists/import").session(a)
                .contentType(MediaType.APPLICATION_JSON).content(dupReq.toString()))
                .andExpect(status().isOk()).andReturn());
        assertEquals(1, dupRes.at("/lists/0/added").asInt());
        assertEquals(1, dupRes.at("/lists/0/duplicates").asInt());
        assertEquals(1, json(mvc.perform(post("/api/lists/import/preview").session(a)
                .contentType(MediaType.APPLICATION_JSON).content(dupFile.toString()))
                .andExpect(status().isOk()).andReturn()).at("/lists/0/fileDuplicate").asInt());
        // 同名现有词表再合并时，文件内重复不重复计数
        JsonNode pvDup = json(mvc.perform(post("/api/lists/import/preview").session(a)
                .contentType(MediaType.APPLICATION_JSON).content(dupFile.toString()))
                .andExpect(status().isOk()).andReturn());
        assertEquals(1, pvDup.at("/lists/0/sameNameDuplicate").asInt());
        assertEquals(1, pvDup.at("/lists/0/fileDuplicate").asInt());

        // 空词表（entries 为空）仍可导入，创建空词表
        ObjectNode emptyFile = fileWithList("纯空词表");
        ObjectNode emptyReq = mapper.createObjectNode();
        emptyReq.set("file", emptyFile);
        JsonNode emptyRes = json(mvc.perform(post("/api/lists/import").session(a)
                .contentType(MediaType.APPLICATION_JSON).content(emptyReq.toString()))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, emptyRes.at("/lists/0/added").asInt());
        assertEquals("created", emptyRes.at("/lists/0/action").asText());
        assertNotNull(emptyRes.at("/lists/0/listId").asLong());
    }

    @Test
    void previewShowsFirstFiveValidSamplesAndDuplicateEstimatesMatchImport() throws Exception {
        MockHttpSession a = login(email("samples"));
        // 前 5 个有效单词及释义；无效条目不进入预览；不足 5 个全部展示
        ObjectNode longFile = mapper.createObjectNode();
        longFile.put("format", "wordsapp-notebook");
        longFile.put("version", 1);
        ArrayNode lists = longFile.putArray("lists");
        ObjectNode longList = lists.addObject();
        longList.put("name", "长词表");
        ArrayNode longEntries = longList.putArray("entries");
        longEntries.addObject().put("word", ""); // 无效，不计入
        for (int i = 1; i <= 7; i++) {
            ObjectNode e = entryNode("word" + i);
            e.put("meaning", "释义" + i);
            longEntries.add(e);
            if (i == 2)
                longEntries.addObject().put("word", 123); // 无效，不计入
        }
        ObjectNode shortList = lists.addObject();
        shortList.put("name", "短词表");
        ArrayNode shortEntries = shortList.putArray("entries");
        for (int i = 1; i <= 2; i++) {
            ObjectNode e = entryNode("small" + i);
            e.put("meaning", "小释义" + i);
            shortEntries.add(e);
        }
        JsonNode pv = json(mvc.perform(post("/api/lists/import/preview").session(a)
                .contentType(MediaType.APPLICATION_JSON).content(longFile.toString()))
                .andExpect(status().isOk()).andReturn());
        assertEquals(7, pv.at("/lists/0/valid").asInt());
        assertEquals(2, pv.at("/lists/0/failed").asInt());
        assertEquals(5, pv.at("/lists/0/samples").size());
        for (int i = 0; i < 5; i++) {
            assertEquals("word" + (i + 1), pv.at("/lists/0/samples/" + i + "/word").asText());
            assertEquals("释义" + (i + 1), pv.at("/lists/0/samples/" + i + "/meaning").asText());
        }
        assertEquals(2, pv.at("/lists/1/samples").size());
        assertEquals("small2", pv.at("/lists/1/samples/1/word").asText());
        assertEquals("小释义2", pv.at("/lists/1/samples/1/meaning").asText());

        // 预览重复数与实际导出一致：合并 = sameNameDuplicate + fileDuplicate，另存 = fileDuplicate
        long existing = createList(a, "重复表",
                List.<Object[]>of(new Object[] {"alpha", "", "A", "手动录入", ""},
                        new Object[] {"beta", "", "B", "手动录入", ""}));
        ObjectNode dupFile = fileWithList("重复表", entryNode("alpha"), entryNode("alpha"),
                entryNode("beta"), entryNode("gamma"), entryNode("gamma"));
        JsonNode dupPv = json(mvc.perform(post("/api/lists/import/preview").session(a)
                .contentType(MediaType.APPLICATION_JSON).content(dupFile.toString()))
                .andExpect(status().isOk()).andReturn());
        int sameNameDuplicate = dupPv.at("/lists/0/sameNameDuplicate").asInt();
        int fileDuplicate = dupPv.at("/lists/0/fileDuplicate").asInt();
        assertEquals(2, sameNameDuplicate);
        assertEquals(2, fileDuplicate);
        assertEquals(5, dupPv.at("/lists/0/samples").size());
        assertTrue(dupPv.at("/lists/0/exists").asBoolean());

        // 合并：existing 已有 alpha/beta，新增 gamma；重复 alpha、alpha、beta、gamma 共 4 个
        ObjectNode mergeReq = mapper.createObjectNode();
        mergeReq.set("file", dupFile);
        mergeReq.putArray("targets").addObject().put("index", 0).put("mode", "merge");
        JsonNode merged = json(mvc.perform(post("/api/lists/import").session(a)
                .contentType(MediaType.APPLICATION_JSON).content(mergeReq.toString()))
                .andExpect(status().isOk()).andReturn());
        assertEquals(existing, merged.at("/lists/0/listId").asLong());
        assertEquals(1, merged.at("/lists/0/added").asInt());
        assertEquals(sameNameDuplicate + fileDuplicate, merged.at("/lists/0/duplicates").asInt());

        // 另存：新建词表，文件内重复 2 个跳过
        ObjectNode saveAsReq = mapper.createObjectNode();
        saveAsReq.set("file", dupFile);
        saveAsReq.putArray("targets").addObject().put("index", 0).put("mode", "new").put("name", "重复表副本");
        JsonNode saved = json(mvc.perform(post("/api/lists/import").session(a)
                .contentType(MediaType.APPLICATION_JSON).content(saveAsReq.toString()))
                .andExpect(status().isOk()).andReturn());
        assertEquals(3, saved.at("/lists/0/added").asInt());
        assertEquals(fileDuplicate, saved.at("/lists/0/duplicates").asInt());
    }

    @Test
    void limitsAndBodySizeAreEnforced() throws Exception {
        MockHttpSession a = login(email("limits"));
        // 超过 100 个词表
        StringBuilder manyLists = new StringBuilder(
                "{\"format\":\"wordsapp-notebook\",\"version\":1,\"lists\":[");
        for (int i = 0; i < 101; i++) {
            if (i > 0)
                manyLists.append(',');
            manyLists.append("{\"name\":\"表").append(i).append("\",\"entries\":[{\"word\":\"w")
                    .append(i).append("\"}]}");
        }
        manyLists.append("]}");
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content(manyLists.toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("文件最多包含 100 个词表"));

        // 单表超过 5000 条
        ObjectNode big = mapper.createObjectNode();
        big.put("format", "wordsapp-notebook");
        big.put("version", 1);
        ObjectNode bigList = big.putArray("lists").addObject();
        bigList.put("name", "大表");
        ArrayNode bigEntries = bigList.putArray("entries");
        for (int i = 0; i < 5001; i++)
            bigEntries.add(entryNode("w" + i));
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content(big.toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("单个词表最多导入 5000 条"));

        // 总条数超过 20000
        ObjectNode totalBig = mapper.createObjectNode();
        totalBig.put("format", "wordsapp-notebook");
        totalBig.put("version", 1);
        ArrayNode totalLists = totalBig.putArray("lists");
        for (int l = 0; l < 5; l++) {
            ObjectNode list = totalLists.addObject();
            list.put("name", "表" + l);
            ArrayNode arr = list.putArray("entries");
            for (int i = 0; i < 4001; i++)
                arr.add(entryNode("w" + i));
        }
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content(totalBig.toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("文件最多导入 20000 条词条"));

        // 请求体超过 5 MB：413
        String padding = "x".repeat(5 * 1024 * 1024);
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content("{\"format\":\"wordsapp-notebook\",\"version\":1,\"lists\":[],\"pad\":\"" + padding
                        + "\"}"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.message").value("导入文件不能超过 5 MB"));
        // 刚好不超过 5 MB 的大文件不会 413（内容无效走 400）
        String almost = "x".repeat(4 * 1024 * 1024);
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content("{\"format\":\"wrong\",\"version\":1,\"lists\":[],\"pad\":\"" + almost + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void failedImportLeavesExistingDataUntouched() throws Exception {
        MockHttpSession a = login(email("keep"));
        long keep = createList(a, "保留词表",
                List.<Object[]>of(new Object[] {"keep", "/kiːp/", "保留", "手动录入", "s:keeps", false}));
        String before = json(mvc.perform(get("/api/lists/{id}", keep).session(a).param("size", "0"))
                .andExpect(status().isOk()).andReturn()).toString();

        ObjectNode good = fileWithList("新表");
        ObjectNode req = mapper.createObjectNode();
        req.set("file", good);
        req.putArray("targets").addObject().put("index", 0).put("mode", "new").put("name", "保留词表");
        mvc.perform(post("/api/lists/import").session(a).contentType(MediaType.APPLICATION_JSON)
                .content(req.toString())).andExpect(status().isBadRequest());
        // 合并请求携带损坏文件：400 且原词表不变
        mvc.perform(post("/api/lists/import").session(a).contentType(MediaType.APPLICATION_JSON)
                .content("{\"file\":{\"format\":\"wordsapp-notebook\",\"version\":1,\"lists\":[{\"name\":\"保留词表\",\"entries\":[{\"word\":\"new\"}]}]},\"targets\":[{\"index\":0,\"mode\":\"bad\"}]}"))
                .andExpect(status().isBadRequest());
        String after = json(mvc.perform(get("/api/lists/{id}", keep).session(a).param("size", "0"))
                .andExpect(status().isOk()).andReturn()).toString();
        assertEquals(before, after);
        mvc.perform(get("/api/lists").session(a)).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void normalizesMissingFieldsAndIgnoresInjectedIdentityFields() throws Exception {
        MockHttpSession a = login(email("inject-a"));
        long aList = createList(a, "A私有词表",
                List.<Object[]>of(new Object[] {"secret", "", "A的释义", "手动录入", ""}));
        MockHttpSession b = login(email("inject-b"));
        ObjectNode file = mapper.createObjectNode();
        file.put("format", "wordsapp-notebook");
        file.put("version", 1);
        file.put("uid", 1);
        file.put("email", "victim@example.com");
        ObjectNode list = file.putArray("lists").addObject();
        list.put("id", aList);
        list.put("listId", aList);
        list.put("uid", 1);
        list.put("name", "注入测试");
        ArrayNode entries = list.putArray("entries");
        ObjectNode bare = entries.addObject();
        bare.put("word", "bare");
        bare.put("id", 99);
        bare.put("lid", aList);
        bare.put("uid", 1);
        bare.put("email", "leak@example.com");
        ObjectNode missing = entries.addObject();
        missing.put("word", "withmissing");
        missing.put("ipa", (String) null);
        missing.put("meaning", (String) null);
        missing.put("exchange", (String) null);

        ObjectNode req = mapper.createObjectNode();
        req.set("file", file);
        JsonNode res = json(mvc.perform(post("/api/lists/import").session(b)
                .contentType(MediaType.APPLICATION_JSON).content(req.toString()))
                .andExpect(status().isOk()).andReturn());
        long newId = res.at("/lists/0/listId").asLong();
        assertNotEquals(aList, newId);
        assertEquals("created", res.at("/lists/0/action").asText());
        JsonNode bareStored = entry(b, newId, "bare");
        assertNotNull(bareStored);
        assertNotNull(bareStored.get("IPA"));
        assertFalse(bareStored.get("IPA").isNull());
        assertEquals("", bareStored.get("IPA").asText());
        assertEquals("", bareStored.get("MEANING").asText());
        assertEquals("", bareStored.get("EXCHANGE").asText());
        assertEquals("文件导入", bareStored.get("SOURCE").asText());
        assertFalse(bareStored.get("SIMPLE").asBoolean());
        JsonNode missingStored = entry(b, newId, "withmissing");
        assertNotNull(missingStored);
        assertEquals("", missingStored.get("IPA").asText());
        assertEquals("", missingStored.get("MEANING").asText());
        assertEquals("文件导入", missingStored.get("SOURCE").asText());
        // 账号 A 的数据没有被注入请求改动
        MvcResult aListRes = mvc.perform(get("/api/lists/{id}", aList).session(a).param("size", "100"))
                .andExpect(status().isOk()).andReturn();
        JsonNode aItems = json(aListRes).get("items");
        assertEquals(1, aItems.size());
        assertEquals("secret", aItems.get(0).get("WORD").asText());
    }

    @Test
    void saveAsAutoNameTruncatesLongListNameToLimit() throws Exception {
        MockHttpSession a = login(email("long-a"));
        long aList = createList(a, "short", List.<Object[]>of(new Object[] {"alpha", "", "阿尔法", "", ""}));
        JsonNode exported = json(export(a, String.valueOf(aList)));
        String longName = "长".repeat(100);
        ((ObjectNode) exported.at("/lists/0")).put("name", longName);

        MockHttpSession b = login(email("long-b"));
        createList(b, longName, List.<Object[]>of(new Object[] {"beta", "", "贝塔", "", ""}));
        JsonNode pv = json(mvc.perform(post("/api/lists/import/preview").session(b)
                .contentType(MediaType.APPLICATION_JSON).content(exported.toString()))
                .andExpect(status().isOk()).andReturn());
        String suggested = pv.at("/lists/0/suggestedNewName").asText();
        assertTrue(suggested.endsWith("（2）"));
        assertTrue(suggested.length() <= 100);
        assertNotEquals(longName, suggested);
        assertTrue(pv.at("/lists/0/exists").asBoolean());

        ObjectNode req = mapper.createObjectNode();
        req.set("file", exported);
        req.putArray("targets").addObject().put("index", 0).put("mode", "new");
        JsonNode res = json(mvc.perform(post("/api/lists/import").session(b)
                .contentType(MediaType.APPLICATION_JSON).content(req.toString()))
                .andExpect(status().isOk()).andReturn());
        assertEquals(suggested, res.at("/lists/0/name").asText());
        assertEquals(1, res.at("/lists/0/added").asInt());
        assertTrue(res.at("/lists/0/name").asText().length() <= 100);
    }

    @Test
    void exportLimitMatchesImportLimit() throws Exception {
        String email = email("maxlists");
        MockHttpSession s = login(email);
        Long uid = db.queryForObject("select id from account where email=?", Long.class, email);
        for (int i = 0; i < 101; i++)
            db.update("insert into lists(uid,name) values(?,?)", uid, "表" + i);
        mvc.perform(get("/api/lists/export").session(s)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("词表超过 100 个，请分批勾选导出"));
        List<Long> ids = db.queryForList("select id from lists where uid=? order by id", Long.class, uid);
        List<String> first101 = new ArrayList<>();
        for (int i = 0; i < 100; i++)
            first101.add(String.valueOf(ids.get(i)));
        first101.add(String.valueOf(ids.get(100)));
        mvc.perform(get("/api/lists/export").session(s).param("ids", String.join(",", first101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("一次最多导出 100 个词表"));
        // 100 个词表可以导出，并且能被另一个账号完整导入（上限一致）
        JsonNode exported = json(export(s, String.join(",", first101.subList(0, 100))));
        assertEquals(100, exported.get("lists").size());
        MockHttpSession b = login(email("maxlists-b"));
        ObjectNode req = mapper.createObjectNode();
        req.set("file", exported);
        mvc.perform(post("/api/lists/import").session(b).contentType(MediaType.APPLICATION_JSON)
                .content(req.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.lists").value(100));
    }

    @Test
    void acceptsBomAndEnforcesPreviewAndImportSizeBoundaries() throws Exception {
        MockHttpSession a = login(email("size"));
        String bom = "\uFEFF" + fileWithList("BOM导入", entryNode("bomword"));
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content(bom)).andExpect(status().isOk())
                .andExpect(jsonPath("$.lists[0].name").value("BOM导入"));
        ObjectNode bomReq = mapper.createObjectNode();
        bomReq.set("file", mapper.readTree(bom.substring(1)));
        mvc.perform(post("/api/lists/import").session(a).contentType(MediaType.APPLICATION_JSON)
                .content(bomReq.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.added").value(1));

        // 4.95 MB 合法文件：预览和导入都通过（导入外层包装体不超过 6 MB）
        ObjectNode nearFile = fileWithList("大文件", entryNode("bigword"));
        nearFile.put("pad", "x".repeat(4_950_000 - 200));
        String nearStr = nearFile.toString();
        assertTrue(nearStr.getBytes(StandardCharsets.UTF_8).length < 5 * 1024 * 1024);
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content(nearStr)).andExpect(status().isOk());
        ObjectNode nearReq = mapper.createObjectNode();
        nearReq.set("file", nearFile);
        String nearReqStr = nearReq.toString();
        assertTrue(nearReqStr.getBytes(StandardCharsets.UTF_8).length < 6 * 1024 * 1024);
        mvc.perform(post("/api/lists/import").session(a).contentType(MediaType.APPLICATION_JSON)
                .content(nearReqStr)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.added").value(1));

        // 超过 5 MB：预览直接 413；导入包装体 <6 MB 但内嵌 file 本身超 5 MB 也 413
        ObjectNode overFile = fileWithList("超大文件", entryNode("overword"));
        overFile.put("pad", "x".repeat(5 * 1024 * 1024));
        String overStr = overFile.toString();
        mvc.perform(post("/api/lists/import/preview").session(a).contentType(MediaType.APPLICATION_JSON)
                .content(overStr)).andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.message").value("导入文件不能超过 5 MB"));
        ObjectNode overReq = mapper.createObjectNode();
        overReq.set("file", overFile);
        String overReqStr = overReq.toString();
        assertTrue(overReqStr.getBytes(StandardCharsets.UTF_8).length < 6 * 1024 * 1024);
        mvc.perform(post("/api/lists/import").session(a).contentType(MediaType.APPLICATION_JSON)
                .content(overReqStr)).andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.message").value("导入文件不能超过 5 MB"));
    }

    @Test
    void concurrentImportsForSameAccountSerializeWithoutDuplicates() throws Exception {
        String email = email("concurrent");
        MockHttpSession a = login(email);
        ObjectNode file = fileWithList("并发导入");
        ArrayNode entries = (ArrayNode) file.at("/lists/0/entries");
        for (int i = 0; i < 20; i++)
            entries.add(entryNode("word" + i));
        ObjectNode req = mapper.createObjectNode();
        req.set("file", file);
        String body = req.toString();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        var ready = new java.util.concurrent.CountDownLatch(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Callable<MvcResult> task = () -> {
            ready.countDown();
            start.await();
            return mvc.perform(post("/api/lists/import").session(a).contentType(MediaType.APPLICATION_JSON)
                    .content(body)).andExpect(status().isOk()).andReturn();
        };
        var f1 = pool.submit(task);
        var f2 = pool.submit(task);
        ready.await();
        start.countDown();
        int added = json(f1.get()).get("totals").get("added").asInt()
                + json(f2.get()).get("totals").get("added").asInt();
        int duplicates = json(f1.get()).get("totals").get("duplicates").asInt()
                + json(f2.get()).get("totals").get("duplicates").asInt();
        pool.shutdown();
        assertEquals(20, added);
        assertEquals(20, duplicates);
        Long uid = db.queryForObject("select id from account where email=?", Long.class, email);
        List<Long> ids = db.queryForList("select id from lists where uid=? and name=?", Long.class, uid, "并发导入");
        assertEquals(1, ids.size());
        assertEquals(20, db.queryForObject("select count(*) from entries where lid=?", Integer.class, ids.get(0)));
    }
}
