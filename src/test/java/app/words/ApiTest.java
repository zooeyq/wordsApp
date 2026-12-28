package app.words;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.containsString;

/** 起一个内存库跑接口冒烟：不注册账号（注册会写 data/mailbox.txt），只测公开接口与鉴权边界。 */
@SpringBootTest
@AutoConfigureMockMvc
class ApiTest {

	@Autowired
	MockMvc mvc;

	@Test
	void setupReportsEmptyInstall() throws Exception {
		mvc.perform(get("/api/setup"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.first").value(true))
			.andExpect(jsonPath("$.localMail").value(true));
	}

	@Test
	void sampleWordsAreSeededWithForms() throws Exception {
		mvc.perform(get("/api/sample"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(12))
			.andExpect(jsonPath("$[0].WORD").isNotEmpty())
			.andExpect(jsonPath("$[0].MEANING").isNotEmpty())
			.andExpect(jsonPath("$[0].EXCHANGE").isNotEmpty());
	}

	@Test
	void privateEndpointsRequireLogin() throws Exception {
		mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/lists")).andExpect(status().isUnauthorized());
		mvc.perform(post("/api/import").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\",\"items\":[]}"))
			.andExpect(status().isUnauthorized());
		mvc.perform(post("/api/lookup").contentType(MediaType.APPLICATION_JSON).content("[\"apple\"]"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void adminEndpointsRejectAnonymous() throws Exception {
		mvc.perform(get("/api/admin")).andExpect(status().isUnauthorized());
		mvc.perform(post("/api/admin/registration").contentType(MediaType.APPLICATION_JSON).content("{\"open\":false}"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void loginFailsForUnknownEmail() throws Exception {
		mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"nobody@example.com\",\"password\":\"password123\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.message").value("登录失败，请检查密码、邮箱验证和账号状态"));
	}

	@Test
	void packagedFrontendIsServedFromStaticResources() throws Exception {
		mvc.perform(get("/index.html"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("wordsApp</title>")))
			.andExpect(content().string(containsString("/assets/index-")));
	}
}
