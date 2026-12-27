package app.words;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 词表分页：单独一个内存库，避免和 ApiTest 的「还没有账号」断言互相干扰。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:pagination;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class PaginationTest {

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate db;
	@Autowired PasswordHasher passwords;

	long listId;
	MockHttpSession session;

	@BeforeEach
	void seed() throws Exception {
		db.update("delete from entries");
		db.update("delete from lists");
		db.update("delete from token");
		db.update("delete from account");
		db.update("insert into account(email,hash,verified,enabled,admin) values(?,?,true,true,false)", "page@example.com", passwords.newHash("password123"));
		long uid = db.queryForObject("select id from account where email=?", Long.class, "page@example.com");
		db.update("insert into lists(uid,name) values(?,?)", uid, "分页测试");
		listId = db.queryForObject("select id from lists where uid=?", Long.class, uid);
		for (int i = 1; i <= 250; i++)
			db.update("insert into entries(lid,word,ipa,meaning,source,exchange) values(?,?,?,?,?,?)", listId, String.format("w%03d", i), "", "释义 " + i, "ECDICT", "");
		MvcResult result = mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"page@example.com\",\"password\":\"password123\"}"))
			.andExpect(status().isOk()).andReturn();
		session = (MockHttpSession) result.getRequest().getSession(false);
		assertNotNull(session, "登录后应该拿到会话");
	}

	@Test
	void firstPageHoldsOneHundredWords() throws Exception {
		mvc.perform(get("/api/lists/" + listId + "?page=1&size=100").session(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.total").value(250))
			.andExpect(jsonPath("$.pages").value(3))
			.andExpect(jsonPath("$.page").value(1))
			.andExpect(jsonPath("$.items.length()").value(100))
			.andExpect(jsonPath("$.items[0].WORD").value("w001"))
			.andExpect(jsonPath("$.items[99].WORD").value("w100"));
	}

	@Test
	void lastPageIsPartial() throws Exception {
		mvc.perform(get("/api/lists/" + listId + "?page=3&size=100").session(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(50))
			.andExpect(jsonPath("$.items[0].WORD").value("w201"));
	}

	@Test
	void pageBelowAndAboveRangeIsClamped() throws Exception {
		mvc.perform(get("/api/lists/" + listId + "?page=0&size=100").session(session))
			.andExpect(jsonPath("$.page").value(1));
		mvc.perform(get("/api/lists/" + listId + "?page=99&size=100").session(session))
			.andExpect(jsonPath("$.page").value(3));
	}

	@Test
	void sizeZeroReturnsWholeList() throws Exception {
		mvc.perform(get("/api/lists/" + listId + "?size=0").session(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.total").value(250))
			.andExpect(jsonPath("$.pages").value(1))
			.andExpect(jsonPath("$.items.length()").value(250));
	}

	@Test
	void anonymousCannotPage() throws Exception {
		mvc.perform(get("/api/lists/" + listId + "?page=1&size=100")).andExpect(status().isUnauthorized());
	}

    @Test
    void simpleEntriesCanBeRestoredFromNormalPages() throws Exception {
        String list = "/api/lists/" + listId;
        long entry = db.queryForObject("select min(id) from entries where lid=?", Long.class, listId);
        String path = list + "/entries/" + entry + "/simple";
        mvc.perform(put(path).session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"simple\":1}")).andExpect(status().isBadRequest());
        for (boolean simple : new boolean[]{true, true, false}) {
            mvc.perform(put(path).session(session).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"simple\":" + simple + "}")).andExpect(status().isOk());
            mvc.perform(get(list).session(session)).andExpect(jsonPath("$.total").value(250))
                    .andExpect(jsonPath("$.items[0].SIMPLE").value(simple));
            mvc.perform(get(list + "?size=0").session(session))
                    .andExpect(jsonPath("$.total").value(simple ? 249 : 250))
                    .andExpect(jsonPath("$.items.length()").value(simple ? 249 : 250));
        }
        db.update("update entries set simple=true");
        mvc.perform(get(list + "?size=0").session(session)).andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.items").isEmpty());
    }
}
