package app.words;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:openapi;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@Transactional
class OpenApiExamplesTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate db;
    @Autowired
    PasswordHasher passwords;
    @Autowired
    ObjectMapper mapper;

    private JsonNode example(JsonNode paths, String path, String method, String key) {
        return paths.required("/api/" + path).required(method).required("requestBody")
                .required("content").required("application/json").required("examples").required(key)
                .required("value");
    }

    private JsonNode documented(JsonNode paths, String path, String method, String key) {
        return paths.required("/api/" + path).required(method).required("responses").required("200")
                .required("content").required("application/json").required("examples").required(key)
                .required("value");
    }

    private JsonNode documentedExample(JsonNode paths, String path, String method, String key) {
        return paths.required("/api/" + path).required(method).required("requestBody").required("content")
                .required("application/json").required("examples").required(key).required("value");
    }

    @Test
    void documentedTransferExamplesMatchResponses() throws Exception {
        var paths = mapper.readTree(Path.of("docs", "wordsApp.openapi.json").toFile()).required("paths");
        var credentials = example(paths, "login", "post", "case1");
        db.update("insert into account(email,hash,verified,enabled) values(?,?,true,true)",
                credentials.get("email").asText(),
                passwords.newHash(credentials.get("password").asText()));
        var login = mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_JSON)
                .content(credentials.toString())).andExpect(status().isOk()).andReturn();
        var session = (MockHttpSession) login.getRequest().getSession(false);
        var batch = example(paths, "import", "post", "case1");
        var created = mvc
                .perform(post("/api/import").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content(batch.toString()))
                .andExpect(status().isOk()).andReturn();
        long listId = mapper.readTree(created.getResponse().getContentAsByteArray()).get("id").asLong();

        // 导出：结构与文档一致，且不含账号隐私字段
        var exportRes = mvc
                .perform(get("/api/lists/export").session(session).param("ids", String.valueOf(listId)))
                .andExpect(status().isOk()).andReturn();
        String exportRaw = new String(exportRes.getResponse().getContentAsByteArray(),
                java.nio.charset.StandardCharsets.UTF_8);
        var exported = mapper.readTree(exportRaw);
        var exportDoc = documented(paths, "lists/export", "get", "case1");
        assertEquals(exportDoc.get("format"), exported.get("format"));
        assertEquals(exportDoc.get("version"), exported.get("version"));
        assertEquals("阅读第一单元", exported.at("/lists/0/name").asText());
        assertEquals(2, exported.at("/lists/0/entries").size());
        assertEquals(exportDoc.at("/lists/0/entries/0").get("word"),
                exported.at("/lists/0/entries/0").get("word"));
        assertFalse(exportRaw.contains(credentials.get("email").asText()));
        assertFalse(exportRaw.contains("\"id\""));

        // 预览：文档示例的统计结果与实际一致（listId 以实际值为准）
        var previewReq = documentedExample(paths, "lists/import/preview", "post", "case1");
        var previewRes = mvc
                .perform(post("/api/lists/import/preview").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content(previewReq.toString()))
                .andExpect(status().isOk()).andReturn();
        var previewActual = mapper.readTree(previewRes.getResponse().getContentAsByteArray());
        var previewDoc = documented(paths, "lists/import/preview", "post", "case1");
        assertEquals(previewDoc.get("totals"), previewActual.get("totals"));
        for (String field : new String[] {"name", "entries", "valid", "failed", "simple", "exists",
                "existingCount", "sameNameDuplicate", "fileDuplicate", "suggestedNewName", "samples"})
            assertEquals(previewDoc.at("/lists/0/" + field), previewActual.at("/lists/0/" + field), field);
        assertFalse(previewActual.at("/lists/0").has("sameNameListId"));
        assertFalse(previewActual.at("/lists/0").has("listId"));

        // 导入：文档示例的合并结果与实际一致
        var importReq = documentedExample(paths, "lists/import", "post", "case1");
        var importRes = mvc
                .perform(post("/api/lists/import").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content(importReq.toString()))
                .andExpect(status().isOk()).andReturn();
        var importActual = mapper.readTree(importRes.getResponse().getContentAsByteArray());
        var importDoc = documented(paths, "lists/import", "post", "case1");
        assertEquals(importDoc.get("totals"), importActual.get("totals"));
        for (String field : new String[] {"action", "added", "duplicates", "failed", "simple"})
            assertEquals(importDoc.at("/lists/0/" + field), importActual.at("/lists/0/" + field), field);
        assertEquals(listId, importActual.at("/lists/0/listId").asLong());
    }

    @Test
    void runDocumentedWorkflowInMemory() throws Exception {
        var paths = mapper.readTree(Path.of("docs", "wordsApp.openapi.json").toFile()).required("paths");
        var credentials = example(paths, "login", "post", "case1");
        db.update("insert into account(email,hash,verified,enabled) values(?,?,true,true)",
                credentials.get("email").asText(),
                passwords.newHash(credentials.get("password").asText()));
        var login = mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_JSON)
                .content(credentials.toString())).andExpect(status().isOk()).andReturn();
        var session = (MockHttpSession) login.getRequest().getSession(false);
        assertNotNull(session);
        var lookup = mvc
                .perform(post("/api/lookup").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content(example(paths, "lookup", "post", "case1").toString()))
                .andExpect(status().isOk()).andReturn();
        var batch = example(paths, "import", "post", "case1");
        assertEquals(batch.get("items"), mapper.readTree(lookup.getResponse().getContentAsByteArray()));
        var result = mvc
                .perform(post("/api/import").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content(batch.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.added").value(2))
                .andExpect(jsonPath("$.pending").value(1)).andReturn();
        long listId = mapper.readTree(result.getResponse().getContentAsByteArray()).get("id").asLong();
        var list = mvc.perform(get("/api/lists/{id}", listId).session(session).param("size", "0"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2)).andReturn();
        var entry = mapper.readTree(list.getResponse().getContentAsByteArray()).at("/items/0/ID")
                .longValue();
        var url = "/api/lists/{id}/entries/{entry}";
        mvc.perform(put(url, listId, entry).session(session).contentType(MediaType.APPLICATION_JSON)
                .content(example(paths, "lists/{id}/entries/{entry}", "put", "case1").toString()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/search").session(session).param("q", "ada"))
                .andExpect(jsonPath("$.shown").value(1))
                .andExpect(jsonPath("$.items[0].ID").value(entry));
        mvc.perform(delete(url, listId, entry).session(session)).andExpect(status().isOk());
        mvc.perform(delete("/api/lists/{id}", listId).session(session)).andExpect(status().isOk());
        mvc.perform(get("/api/lists/{id}", listId).session(session)).andExpect(status().isNotFound());
    }
}
