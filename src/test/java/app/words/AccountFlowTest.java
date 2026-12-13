package app.words;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:accountFlow;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@Transactional
class AccountFlowTest {
    static class TestMailbox extends MailService {
        String code;

        @Override
        void deliver(String email, String code, String action) {
            this.code = code;
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        TestMailbox mailbox() {
            return new TestMailbox();
        }
    }

    @Autowired
    TestMailbox mailbox;
    @Autowired
    MockMvc mvc;

    private static final String CREDENTIALS = """
            {"email":"first@example.com","password":"password123"}
            """;

    private MockHttpServletRequestBuilder send(String path, String body) {
        return post("/api/" + path).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpSession createAdmin() throws Exception {
        mvc.perform(send("register", CREDENTIALS)).andExpect(status().isOk());
        mvc.perform(send("verify", "{\"code\":\"" + mailbox.code + "\"}")).andExpect(status().isOk());
        return (MockHttpSession) mvc.perform(send("login", CREDENTIALS)).andExpect(status().isOk())
                .andReturn().getRequest().getSession();
    }

    @Test
    void firstAccountIsAdminAndPasswordChangeExpiresSession() throws Exception {
        var session = createAdmin();
        mvc.perform(get("/api/me").session(session)).andExpect(jsonPath("$.ADMIN").value(true))
                .andExpect(jsonPath("$.HASH").doesNotExist());
        mvc.perform(send("admin/invite", "{}").session(session))
                .andExpect(jsonPath("$.code").isNotEmpty());
        mvc.perform(send("password", """
                {"old":"password123","password":"another-password"}
                """).session(session)).andExpect(status().isOk());
        mvc.perform(get("/api/me").session(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void resetCodeIsSingleUse() throws Exception {
        createAdmin();
        mvc.perform(send("recover", CREDENTIALS)).andExpect(status().isOk());
        String reset = """
                {"code":"%s","password":"another-password"}
                """.formatted(mailbox.code);
        mvc.perform(send("reset", reset)).andExpect(status().isOk());
        mvc.perform(send("reset", reset)).andExpect(status().isBadRequest());
    }
}