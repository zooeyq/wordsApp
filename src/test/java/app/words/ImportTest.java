package app.words;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:importTest;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class ImportTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate db;
    @Autowired
    PasswordHasher passwords;

    @Test
    void lookupAndImportPreserveOrderAndCountDuplicates() throws Exception {
        db.update("insert into account(email,hash,verified,enabled,admin) values(?,?,true,true,false)",
                "import@example.com", passwords.newHash("password123"));
        var session = (MockHttpSession) mvc
                .perform(post("/api/login").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email":"import@example.com","password":"password123"}
                        """)).andExpect(status().isOk()).andReturn().getRequest().getSession();
        mvc.perform(
                post("/api/lookup").session(session).contentType(MediaType.APPLICATION_JSON).content("""
                        ["Loophole","unknown-test-word","Loophole"]
                        """)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].word").value("Loophole"))
                .andExpect(jsonPath("$[0].source").value("校订"))
                .andExpect(jsonPath("$[1].meaning").value(""))
                .andExpect(jsonPath("$[2].word").value("Loophole"));
        mvc.perform(post("/api/import").session(session).contentType(MediaType.APPLICATION_JSON).content(
                """
                        {"name":"Test","items":[{"word":"harbor","meaning":"港口"},{"word":"harbour"},{"word":"harbor"}]}
                        """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.added").value(2))
                .andExpect(jsonPath("$.pending").value(1)).andExpect(jsonPath("$.duplicates").value(1));
    }
}
