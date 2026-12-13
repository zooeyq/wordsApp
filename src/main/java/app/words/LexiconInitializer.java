package app.words;

import java.io.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
class LexiconInitializer implements ApplicationRunner {
    private final JdbcTemplate db;

    LexiconInitializer(JdbcTemplate db) {
        this.db = db;
    }

    public void run(org.springframework.boot.ApplicationArguments args) throws IOException {
        seedSamples();
        correct();
    }

    private void seedSamples() throws IOException {
        try (var in = new BufferedReader(
                new InputStreamReader(new ClassPathResource("sample.tsv").getInputStream(),
                        java.nio.charset.StandardCharsets.UTF_8))) {
            for (String line : in.lines().toList()) {
                var c = line.split("\\t");
                if (db.queryForObject("select count(*) from lexicon where word=?", Integer.class,
                        c[0]) == 0)
                    db.update("insert into lexicon(word,ipa,meaning,source,exchange) values(?,?,?,?,?)",
                            c[0], c[1], c[2], "内置示例", c.length > 3 ? c[3] : "");
            }
        }
    }

    // 校订表随 jar 发布：覆盖 lexicon，并刷新导入时复制过去的旧释义；source=手动录入 的保留用户改写。
    void correct() throws IOException {
        try (var in = new BufferedReader(
                new InputStreamReader(new ClassPathResource("corrections.tsv").getInputStream(),
                        java.nio.charset.StandardCharsets.UTF_8))) {
            for (String line : in.lines().toList()) {
                line = line.strip();
                if (line.isEmpty() || line.startsWith("#"))
                    continue;
                var c = line.split("\\t", 2);
                if (c.length < 2 || c[0].isBlank() || c[1].isBlank())
                    continue;
                String w = c[0].strip(), m = c[1].strip();
                db.update("merge into lexicon(word,meaning,source) key(word) values(?,?,'校订')", w, m);
                db.update(
                        "update entries set meaning=?,source='校订' where lower(word)=lower(?) and source in ('ECDICT','校订')",
                        m, w);
            }
        }
    }
}
