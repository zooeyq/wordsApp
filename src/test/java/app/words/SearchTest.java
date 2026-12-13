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

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 查词：total 是全部命中数，items 最多 300 条，且只搜自己的词表。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:search;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class SearchTest {

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate db;
	@Autowired PasswordHasher passwords;

	MockHttpSession session;

	@BeforeEach
	void seed() throws Exception {
		db.update("delete from entries");
		db.update("delete from lists");
		db.update("delete from token");
		db.update("delete from account");
		db.update("insert into account(email,hash,verified,enabled,admin) values(?,?,true,true,false)", "find@example.com", passwords.newHash("password123"));
		long uid = db.queryForObject("select id from account where email=?", Long.class, "find@example.com");
		db.update("insert into lists(uid,name) values(?,?)", uid, "查词测试");
		long lid = db.queryForObject("select id from lists where uid=?", Long.class, uid);
		for (int i = 1; i <= 350; i++)
			db.update("insert into entries(lid,word,ipa,meaning,source,exchange) values(?,?,?,?,?,?)", lid, String.format("test%03d", i), "", "释义 " + i, "ECDICT", "");
		db.update("insert into entries(lid,word,ipa,meaning,source,exchange) values(?,?,?,?,?,?)", lid, "Keep", "", "保留", "ECDICT", "");

		// 另一个账号的词表，不能出现在 test 的搜索结果里
		db.update("insert into account(email,hash,verified,enabled,admin) values(?,?,true,true,false)", "other@example.com", passwords.newHash("password123"));
		long other = db.queryForObject("select id from account where email=?", Long.class, "other@example.com");
		db.update("insert into lists(uid,name) values(?,?)", other, "别人的词表");
		long otherList = db.queryForObject("select id from lists where uid=?", Long.class, other);
		db.update("insert into entries(lid,word,ipa,meaning,source,exchange) values(?,?,?,?,?,?)", otherList, "test999", "", "别人的", "ECDICT", "");

		MvcResult result = mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"find@example.com\",\"password\":\"password123\"}"))
			.andExpect(status().isOk()).andReturn();
		session = (MockHttpSession) result.getRequest().getSession(false);
		assertNotNull(session, "登录后应该拿到会话");
	}

	@Test
	void reportsTotalButCapsItemsAt300() throws Exception {
		mvc.perform(get("/api/search?q=test").session(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.total").value(350))
			.andExpect(jsonPath("$.shown").value(300))
			.andExpect(jsonPath("$.items.length()").value(300))
			.andExpect(jsonPath("$.items[0].WORD").value("test001"));
	}

	@Test
	void matchesSubstringIgnoringCase() throws Exception {
		mvc.perform(get("/api/search?q=KEEP").session(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.total").value(1))
			.andExpect(jsonPath("$.items[0].WORD").value("Keep"));
	}

	@Test
	void doesNotLeakOtherAccountsWords() throws Exception {
		// 「test999」只存在于另一个账号的词表里，当前账号搜不到
		mvc.perform(get("/api/search?q=test999").session(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.total").value(0))
			.andExpect(jsonPath("$.items.length()").value(0));
	}

	@Test
	void anonymousCannotSearch() throws Exception {
		mvc.perform(get("/api/search?q=test")).andExpect(status().isUnauthorized());
	}
}
